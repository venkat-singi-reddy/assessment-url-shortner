# Implementation plan

## 1. What was asked

| Source | Requirement |
|---|---|
| Assessment brief | A URL shortener service with core APIs, analytics and reliability features |
| Assessment brief | An **agentic SDLC orchestration layer**: dependency graph, entry/exit gates, parallel paths, human approvals, retry / fallback / rollback / safe-stop, policy guardrails, audit trail, reliability metrics, dynamic re-planning |
| Assessment brief | Three scenarios (greenfield, brownfield, ambiguous), each showing decomposition, orchestration and validation |
| Product owner | Spring Boot 4.x, Java 21, Data JPA, H2, and an index page in HTML and JavaScript |
| Product owner | Enter URLs to shorten; list many short URLs; each row has View, Edit and Delete; **only View reveals the original URL** |
| Product owner | Tests, screenshots, an API sequence diagram, a tech stack diagram and a maintained README, all in this repository |

### Ambiguities and how they were resolved

| Ambiguity | Decision | Why |
|---|---|---|
| "display multiple shorten url roles" | Read as *rows* | The next sentence describes each row's actions |
| "only view only record can show original url" | The **list API omits** `originalUrl`; only the single-record API returns it. The edit form says so instead of pre-filling it | Hiding it only in the browser would still leak it through the network tab |
| "enter urls" (plural) | The form takes one URL per line and reports a result per line | Covers both readings |
| Does the brief want the shortener or the orchestrator? | Both, as two independent Maven modules | The brief calls orchestration the critical differentiator, and the shortener is the codebase the orchestrator works on |
| Must agents call an LLM? | No. A deterministic author is the default, Claude is optional | A reviewer can run everything without a key, and results are repeatable |

## 2. Shape of the solution

- `url-shortener/`: the Spring Boot service and its index page.
- `sdlc-orchestrator/`: a plain Java 21 command line tool. It copies `url-shortener/` into an isolated workspace, takes a requirement through a gated graph of agents, runs the real Maven test suite against the result, and emits a **patch for a human to review**. It never changes the repository itself.

## 3. Work breakdown

| # | Task | Depends on | Done when |
|---|---|---|---|
| 1 | Schema, entities, repositories | none | Flyway migration validates against JPA |
| 2 | Link API: create, list, view, edit, delete | 1 | Integration tests cover success and failure of every verb |
| 3 | Redirect and click analytics | 1 | Redirects survive analytics failure |
| 4 | Reliability: collision retry, optimistic locking, rate limit, bounded async writes, health | 2, 3 | Each has a test that fails without it |
| 5 | Index page | 2 | Browser test drives every row action |
| 6 | Orchestration engine | none | Unit tests cover gates, parallelism, retry, fallback, rollback, safe-stop, re-plan |
| 7 | Agents, policies, audit log, metrics | 6 | Tampering with the audit log is detected |
| 8 | Three scenarios | 2, 7 | Each runs end to end and its patch passes the service's tests |
| 9 | Diagrams, screenshots, README, summary | 5, 8 | Every command in the README has been run |

Tasks 1 to 5 and 6 to 7 are independent tracks that meet at task 8.

## 4. Main risks

| Risk | Mitigation |
|---|---|
| An agent writes outside its remit | Path allow-list per role, enforced on every write; policy scan before release |
| An approval is reused after the content changed | An approval is bound to the hash of what was reviewed |
| Generated code reads secrets while its tests run | The test process gets a scrubbed environment. It is not a full sandbox, which is a documented limitation |
| Slow analytics slow down redirects | Clicks go to a bounded queue; when it is full they are dropped and counted |
| Two people edit the same link | Version check returns 409 instead of overwriting |
