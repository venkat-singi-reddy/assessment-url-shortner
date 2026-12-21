# How each section of the assessment was handled

The headings follow the assessment document. Setup instructions are in the [README](README.md).

## 1. Objective

*A working prototype that turns a requirement into a reviewable engineering outcome with an agentic execution model.*

`sdlc-orchestrator` takes a requirement in plain text and ends with a patch, a report, an audit log and metrics. In between it really copies the service, changes it, and runs the full Maven test suite. People decide at up to three checkpoints. Nothing reaches the repository unless a person applies the patch.

## 2. Scenario

*A URL shortener from scratch, with core APIs, analytics and reliability features.*

| Asked for | Where |
|---|---|
| Core APIs | Create, list, view, edit, delete, redirect: [`link`](url-shortener/src/main/java/com/assessment/urlshortener/link), [`redirect`](url-shortener/src/main/java/com/assessment/urlshortener/redirect) |
| Analytics | Total clicks, clicks per day, top referrers: [`analytics`](url-shortener/src/main/java/com/assessment/urlshortener/analytics) |
| Reliability | Collision retry, version check on edits, background click storage with a bounded queue, rate limit, health probes, graceful shutdown |
| Use of AI assistance | The code and documents were written with Claude Code from the product owner's instructions. The product owner reviews the result in the pull request |

The index page only demonstrates the backend.

| | |
|---|---|
| ![Shorten several URLs](docs/screenshots/01-shorten-many-urls.png) | ![View shows the original URL](docs/screenshots/03-view-shows-original-url.png) |
| ![Edit](docs/screenshots/04-edit.png) | ![Delete](docs/screenshots/05-delete.png) |

## 3. Scope

| Scope item | Covered by |
|---|---|
| Greenfield | The service itself, and the bulk creation scenario |
| Brownfield | The bot traffic scenario |
| Test and documentation improvements | Every scenario has separate test and documentation tasks |
| Well-defined and ambiguous requirements | Two scenarios are well defined, one is ambiguous |

## 4. Core requirements

### 1) Requirement understanding

[`RequirementAnalyst`](sdlc-orchestrator/src/main/java/com/assessment/orchestrator/agent/RequirementAnalyst.java) restates the requirement as an engineering problem and classifies it. "Make the short links safer" can mean different features, so it asks a person instead of guessing. The product owner's own ambiguous wishes and how they were read are listed in the [plan](docs/PLAN.md#ambiguities-and-how-they-were-resolved).

### 2) Task decomposition

The work plan contains tasks with roles and dependencies, acceptance criteria, assumptions and exclusions. Each task becomes a stage of the graph. In the block list scenario, "enforce the list" waits for "BlockedHosts component", while tests and documentation run beside them.

### 3) Codebase reasoning

[`CodebaseAnalyst`](sdlc-orchestrator/src/main/java/com/assessment/orchestrator/agent/CodebaseAnalyst.java) reads the Java sources, finds components, their roles, endpoints and who uses whom, and lists the components a change affects. It works on names in the source text, not on a full Java model.

### 4) Workflow orchestration

| Asked for | How | Proof |
|---|---|---|
| Explicit dependency graph | [`SdlcPlanner`](sdlc-orchestrator/src/main/java/com/assessment/orchestrator/agent/SdlcPlanner.java), [diagram](docs/diagrams/orchestration-graph.png) | `EngineTest.refusesGraphsThatCannotBeOrdered` |
| Entry and exit gates | `Gate` on every stage; for example, no release without approval, no readiness with an unproven criterion | `gatesBlockTheStagesBehindThem`, `anOutputThatFailsTheExitGateIsNotPassedOn` |
| Sequential and parallel paths with synchronization | Tasks run in parallel and meet at `integration`; tests and policy review run in parallel and meet at `release-readiness` | `independentStagesRunAtTheSameTimeAndMeetAtTheNextOne` |
| Cross-stage context and decision lineage | Stages pass typed artifacts. The audit log records the input and output hash of each one | [Sample audit log](docs/sample-runs/ambiguous/audit.jsonl) |
| Human approval for high-impact actions | Design and release. An approval is tied to the reviewed content | `anApprovalIsVoidOnceTheApprovedContentChanges` |
| Bounded retries | 3 attempts, only for failures that can pass by themselves | `retriesTransientFailures`, `doesNotRetryWhatCannotImprove` |
| Fallback | Next agent in the list, for example Claude, then playbook | `usesTheFallbackWhenThePrimaryAgentGivesUp` |
| Rollback | Workspace discarded, tasks redone with the failure as feedback, at most twice | `rollsBackWithFeedbackUntilTheCheckPasses`, [brownfield report](docs/sample-runs/brownfield/report.md) |
| Safe stop | On limits, on lack of progress, or by the `stop` command; `resume` continues | `aStopRequestInterruptsRunningWorkAndTheRunCanContinueLater` |
| Policy guardrails | 8 rules for security, compliance and change control in [`ChangePolicy`](sdlc-orchestrator/src/main/java/com/assessment/orchestrator/governance/ChangePolicy.java) | `ChangePolicyTest` |
| Audit-grade traceability | Append-only log; each event contains the hash of the one before | `AuditLogTest` |
| Reliability metrics | Success rate, retries, rollbacks, mean time to recover, end-to-end time, per run and overall | `MetricsTest`, `metrics` command |
| Dynamic re-planning | The graph is recalculated after every stage; outdated stages are redone, others kept | `anUpstreamChangeRedoesOnlyWhatDependsOnTheNewValue`, `asksInsteadOfGuessingAndReplansWhenTheAnswerChanges` |

### 5) Engineering output generation

Each scenario produces code, tests and documentation as one patch. API and schema definitions of the service: [openapi.json](docs/openapi.json), [V1__create_links.sql](url-shortener/src/main/resources/db/migration/V1__create_links.sql).

### 6) Validation and risk control

A release needs a passing full test suite, no policy violation, and a passing test for every acceptance criterion. Every design lists risks with mitigations. Failure scenarios of the service are in [DESIGN.md](docs/DESIGN.md#what-can-go-wrong).

### 7) Controlled autonomy

| Agents may | Only a person may |
|---|---|
| Analyse, plan, design | Decide what an ambiguous requirement means |
| Write code, tests and documentation in a throw-away copy | Approve the design and the release |
| Run the tests and retry within limits | Apply the patch to the repository |
| Stop themselves | Resume a stopped run |

### 8) Final engineering summary

Every run writes `report.md` with plan, rationale, artifacts, risks, validation, assumptions, human decisions and metrics. The summary of the whole submission is below.

## 5. Deliverables

| Deliverable | Where |
|---|---|
| Working prototype | [README](README.md#run-the-service) |
| Architecture overview | [DESIGN.md](docs/DESIGN.md), with design, sequence and tech stack diagrams |
| Three scenarios | Below |
| Setup instructions | [README](README.md) |
| Testing approach, limitations, trade-offs | Below |

### The three scenarios

| | Greenfield | Brownfield | Ambiguous |
|---|---|---|---|
| Requirement | "Let API clients shorten many URLs with one call" | "Our click numbers are wrong: do not count bot traffic as clicks" | "Make the short links safer" |
| Decomposition | API, tests, guide | Filter in the redirect path, tests, release note | Depends on the answer: block list (4 tasks) or default lifetime (3 tasks) |
| What it shows | Parallel tasks, retry after an injected fault | Impact analysis; the first draft breaks an existing test, is rolled back and corrected | Question to a person; the answer is changed, the plan is replaced |
| Validation | 45 tests pass, 3 of 3 criteria proven | 44 tests pass, 3 of 3 criteria proven | 45 tests pass, 3 of 3 criteria proven |
| Evidence | [report](docs/sample-runs/greenfield/report.md), [patch](docs/sample-runs/greenfield/change.patch) | [report](docs/sample-runs/brownfield/report.md), [patch](docs/sample-runs/brownfield/change.patch) | [report](docs/sample-runs/ambiguous/report.md), [patch](docs/sample-runs/ambiguous/change.patch) |

The saved runs are demonstrations. "demo-reviewer" is not a real reviewer: approvals in the first two runs were automatic, and those in the third were entered by script.

### Testing approach

| Level | What | Tests |
|---|---|---|
| Unit | URL rules, code generation, collision retry, click queue, rate limit | 27 |
| API | The whole service over HTTP calls with an in-memory H2 database | 15 |
| Browser | Every action of the index page in Chromium ([script](e2e/index-page.cjs)) | 1 script |
| Engine and governance | Each control from section 4, with small fake agents | 39 |
| Agents and command line | Real agents on a copy of the real service; only the Maven run is replaced | 18 |
| End to end | The three scenarios with the real Maven run | 3 runs |

### Trade-offs

| Choice | Gain | Price |
|---|---|---|
| Prepared playbooks by default | Repeatable, free, no key needed | Only four known requirements work without Claude |
| Clicks stored in the background | Fast redirects that survive statistics failures | Clicks can be lost in a crash or overload |
| Files instead of a database for runs | Easy to read and review | One user at a time |
| Full test suite for each attempt | Finds side effects in old code, as in the brownfield run | About 20 to 40 seconds per attempt |

### Limitations

- **The default agents are deterministic.** Their changes, including the faulty first draft of the brownfield scenario, were written in advance. Orchestration, integration, tests, policy checks and rollback are real.
- **`--author claude` has not been run against the real API.** It is tested against a local stand-in. With it, acceptance criteria for unknown requirements must be judged by a person.
- **Test runs are not a sandbox.** Generated code runs with a reduced environment, without API keys, but with the user's file access. Use a container before trusting it with unknown authors.
- **Names are not verified.** `--by` records what was typed. A real setup needs sign-in and a rule that authors cannot approve their own work.
- **The audit log reveals tampering but does not prevent it.** Someone who can rewrite both the log and the state file can hide it. Real audit storage should be write-once.
- **The policy rules are text patterns.** They catch common mistakes, not a determined attacker.
- **The service has no sign-in** and runs as a single instance.

## 6. Evaluation criteria

| Criterion | Where to look first |
|---|---|
| Effectiveness of orchestration | [Ambiguous run report](docs/sample-runs/ambiguous/report.md), section "Problems and how the run reacted" |
| Architecture and design | [DESIGN.md](docs/DESIGN.md) |
| Depth of decomposition | "Work plan" in each report |
| Quality of outputs | The three patches |
| Validation and risk management | [Brownfield report](docs/sample-runs/brownfield/report.md) |
| Clarity of decisions | Decision tables in [DESIGN.md](docs/DESIGN.md), each with the rejected alternative |
| Core engineering principles | Tests, small modules, [CI workflow](.github/workflows/ci.yml) |
| Engineering judgment | Trade-offs and limitations above |

## 7. Expectation

*Agents execute under defined autonomy boundaries; humans own oversight, approvals and final quality.*

The boundaries are enforced in code, not only described: agents cannot change run state, cannot write outside their folders, cannot reuse an approval for changed content, and cannot apply their own patch.
