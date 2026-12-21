# URL shortener with an agentic delivery workflow

This repository holds two things:

- **[`url-shortener`](url-shortener)**: a Spring Boot service that shortens URLs and counts clicks, with an index page that demonstrates the API.
- **[`sdlc-orchestrator`](sdlc-orchestrator)**: a command line tool that takes a requirement for that service through analysis, design, code, tests, policy review and human approval, and produces a tested patch.

| Read this | For |
|---|---|
| [ASSESSMENT.md](ASSESSMENT.md) | How each section of the assessment was handled |
| [docs/DESIGN.md](docs/DESIGN.md) | Architecture, diagrams and decisions |
| [docs/IMPLEMENTATION_STEPS.md](docs/IMPLEMENTATION_STEPS.md) | How it was built, step by step |
| [docs/PLAN.md](docs/PLAN.md) | The plan written before the code |
| [docs/sample-runs](docs/sample-runs) | Reports, patches and audit logs of the three scenarios |

![Index page with the list of short URLs](docs/screenshots/02-list.png)

## Run the service

You need Java 21, Maven 3.9 or later, and Git. Run all commands from the repository root. They are written to work in the Windows command prompt too, but have only been run on Linux so far.

```
mvn package
java -jar url-shortener/target/url-shortener-1.0.0.jar
```

Open <http://localhost:8080>. Links are stored in `data/`, so they survive a restart.

| Setting (environment variable) | Default | Purpose |
|---|---|---|
| `PORT` | `8080` | HTTP port |
| `APP_BASE_URL` | taken from the request | Public address used in short URLs. Set it in production |
| `CREATE_LIMIT_PER_MINUTE` | `60` | New links allowed per client address and minute |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | H2 file `./data/links` | Database |

## API

| Call | Purpose | Answers |
|---|---|---|
| `POST /api/v1/links` | Shorten a URL. Optional `customCode` and `expiresAt` | 201, 400, 409 code taken, 429 too many |
| `GET /api/v1/links?page=0&size=20` | List short URLs, **without** the original URL | 200 |
| `GET /api/v1/links/{id}` | View one link, **with** the original URL | 200, 404 |
| `PATCH /api/v1/links/{id}` | Change URL or expiry. Needs the `version` last read | 200, 400, 404, 409 changed meanwhile |
| `DELETE /api/v1/links/{id}` | Delete a link and its clicks | 204, 404 |
| `GET /api/v1/links/{id}/analytics?days=7` | Clicks per day and top referrers | 200, 404 |
| `GET /{code}` | Follow a short link | 302, 404, 410 expired |

Example (in Windows PowerShell, use the interactive reference below instead):

```
curl -X POST http://localhost:8080/api/v1/links -H "Content-Type: application/json" -d "{\"url\": \"https://example.com/a/long/address\"}"
```

Interactive reference: <http://localhost:8080/swagger-ui/index.html>. The same description is in [docs/openapi.json](docs/openapi.json). Health: `/actuator/health`. Lost clicks: `/actuator/metrics/clicks.dropped`.

## Run the orchestrator

Build first with `mvn package`. A run needs no API key and does not change `url-shortener`.

```
java -jar sdlc-orchestrator/target/sdlc-orchestrator.jar run --scenario ambiguous
```

The run stops when it needs a person and prints the next command, for example:

```
java -jar sdlc-orchestrator/target/sdlc-orchestrator.jar answer  RUN safer=block-hosts --by Ann
java -jar sdlc-orchestrator/target/sdlc-orchestrator.jar approve RUN design-approval --by Ann
java -jar sdlc-orchestrator/target/sdlc-orchestrator.jar approve RUN release-approval --by Ann
```

Read `runs/RUN/report.md` before each approval. After the last one, `runs/RUN/change.patch` is ready, and the report shows the commands that apply and undo it.

| Try this | To see |
|---|---|
| `run --scenario greenfield` | A new feature in new files |
| `run --scenario brownfield` | A change to existing code whose first draft fails a test and is rolled back |
| `answer RUN safer=limit-lifetime --by Ann` after the design was approved | Re-planning, and the old approval losing its effect |
| `run --scenario greenfield --fault codebase-analysis=2` | Retries |
| `reject RUN design-approval --by Ann --reason "..."` | A rejected run |
| `verify-audit RUN`, `metrics` | Audit check, reliability figures |
| `run --scenario greenfield --by Ann --unattended` | A demo without pauses; the report marks approvals as automatic |

To let Claude write the changes, including for requirements no playbook covers, add `--author claude`. This sends the affected source files to the Claude API and costs money. Sign in first:

```
ant auth login   # or set ANTHROPIC_API_KEY, ant CLI: https://platform.claude.com/docs/en/cli-sdks-libraries/cli/quickstart
```

This mode is tested against a local stand-in for the API, not yet against the real one.

## Tests

`mvn verify` runs all 100 tests: 42 for the service (96% line coverage, report in `url-shortener/target/site/jacoco`) and 58 for the orchestrator.

### Browser test

It clicks through every action on the index page and renews the screenshots. Start the service with an empty in-memory database:

```
java -jar url-shortener/target/url-shortener-1.0.0.jar --spring.datasource.url=jdbc:h2:mem:demo
```

In a second terminal:

```
cd e2e
npm install
npx playwright install chromium
npm test
```

## Limitations

- There is no sign-in. Anyone who can reach the service can list, view, edit and delete every link.
- H2 and the in-memory rate limit suit one instance. See [Scaling](docs/DESIGN.md#scaling).
- By default the orchestrator writes code from four prepared playbooks. See [Limitations in ASSESSMENT.md](ASSESSMENT.md#limitations).

Licensed under the [Apache License 2.0](LICENSE).
