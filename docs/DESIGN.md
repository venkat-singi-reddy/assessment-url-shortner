# Design

The images below are generated from the `.mmd` files in [diagrams](diagrams).

## Tech stack

![Tech stack](diagrams/tech-stack.png)

| Choice | Why |
|---|---|
| Spring Boot 4.2, Java 21, Data JPA, H2 | Given by the product owner |
| Flyway | The schema is explicit, versioned and reviewed. Hibernate only validates it |
| Plain JavaScript page | The page only demonstrates the backend, so a frontend build would add cost without benefit |
| Orchestrator without Spring | It is a short-lived command, and its engine is easier to test and reason about as plain classes |
| Two independent Maven modules | The orchestrator copies the service and builds it alone |

## URL shortener

![Components of the service](diagrams/service-design.png)

![Data model](diagrams/data-model.png)

### API sequence

![API sequence: create, list, view, edit, delete](diagrams/sequence-api.png)

### Redirect sequence

![Redirect sequence](diagrams/sequence-redirect.png)

### Decisions

| Decision | Because | Rejected |
|---|---|---|
| The list API omits the original URL | Hiding it only in the page would still send it to every browser | Hiding a table column |
| 302 with `no-store` | Browsers remember a 301, which would hide edits, deletions and clicks | 301 |
| Random codes with a unique constraint and retry | Sequential codes would let anyone walk through all links | Encoded ids |
| Clicks are stored in the background and dropped when the queue is full | A redirect must not wait for, or fail with, statistics. Losses are counted | Writing the click inside the request |
| Only the referrer's host is stored; no IP address, no user agent | Full referrers can contain personal data, and no report needs it | Storing the raw request |
| Edits carry a version | The second of two simultaneous edits gets a 409 instead of silently winning | Last write wins |
| Errors use `application/problem+json` | One standard shape that names the invalid field | A custom error format |

### What can go wrong

| Failure | Behavior |
|---|---|
| Generated code already exists | New code, up to 5 attempts |
| Click storage is slow or down | Redirects continue; `clicks.dropped` rises |
| Shutdown with clicks in the queue | Up to 5 seconds to store them, then a warning with the number lost |
| A client creates links in a loop | 429 with `Retry-After` |
| `javascript:` URL, `https://bank.example@evil.example`, link back to this service | Refused with a reason |

### Scaling

1. Move from H2 to a server database such as PostgreSQL. The access code is JPA; review the Flyway script for it.
2. Move the rate limit to the gateway or a shared store. Behind a proxy, the service sees the proxy's address as the client.
3. Add a short-lived cache for `code → URL` in front of the redirect lookup.
4. Replace the in-process click queue with a message broker, and summarize old clicks per day.

## Orchestrator

![Components of the orchestrator](diagrams/orchestrator-design.png)

### Orchestration graph

![Orchestration graph](diagrams/orchestration-graph.png)

Hexagons are human checkpoints, dotted lines are what happens when something fails or changes.

### Sequence of the brownfield run

![Sequence of a run with a rollback](diagrams/sequence-orchestrator.png)

### How it works

**The graph is a function of the results so far.** After every stage the engine asks `SdlcPlanner` for the graph again. The clarification stage exists only for ambiguous requirements, and the task stages come from the work plan. A changed plan therefore changes the graph.

**Hashes decide what is still valid.** Each finished stage remembers the hash of its inputs.

- If an input changes, the stage is redone.
- If a redone stage produces the same output, the stages behind it are kept.
- An approval is valid only for the hash of what the person reviewed, so it expires when the content changes.
- The source tree is an input too. If somebody edits the service during a run, continuing the run starts again at the analysis.

**Failures climb a ladder**, and each step is bounded:

1. *Retry* with growing pauses, up to 3 attempts, only for failures that can pass by themselves.
2. *Fallback* to the next agent, for example from Claude to a playbook.
3. *Rollback*: discard the workspace and redo the tasks with the failure as feedback, at most twice.
4. *Safe stop*: when limits are reached, when a redo changed nothing, or when a person runs `stop`. State is saved, and `resume` continues.

**Agents have little power.** They receive a read-only context and return an artifact. Only the engine changes state, only the integrator writes files, and only into a throw-away copy. The result is a patch that a person applies.

| Guardrail | Rule |
|---|---|
| `path-scope` | Code, test and documentation authors may write only to their own folders. `pom.xml` is off limits |
| `protected-files` | Applied database migrations cannot be edited |
| `no-secrets`, `no-process-or-reflection`, `no-sql-concatenation` | Suspicious content is refused |
| `no-disabled-tests`, `tests-included` | Tests cannot be switched off or left out |
| `change-size` | At most 600 changed lines, so that a person can really review them |

The policy review also rates the risk: HIGH for schema changes, MEDIUM for edits to existing code, LOW for new files only.

### Decisions

| Decision | Because | Rejected |
|---|---|---|
| Own small engine | The graph, gates and re-planning are what the assessment asks to see, and need about 400 lines | A workflow product, which would hide them and need a server |
| Prepared playbooks by default, Claude on request | A reviewer can run everything without a key, with repeatable results | Requiring an LLM |
| Files for state and audit | Readable, and enough for one user | A database |
| Fresh copy for each integration | Rollback needs no undo logic that could itself fail | Reverting edits in place |
| Metrics calculated from the audit log | They cannot contradict it | Separate counters |
