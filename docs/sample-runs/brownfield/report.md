# Run 20261221-231744-824-brownfield

**Status:** SUCCEEDED

**Requirement:** Our click numbers are wrong: do not count bot traffic as clicks

## Requirement understanding

- Kind: brownfield
- Engineering problem: Count only visits by people: redirect bots as before, but leave them out of the click statistics

## Impact on the codebase

30 source files analysed, 7 endpoints.

| Component | Why |
|---|---|
| `ClickRecorder` | changed or used directly |
| `RedirectController` | changed or used directly |

## Work plan

Goal: Count only visits by people: redirect bots as before, but leave them out of the click statistics

| Task | Role | Depends on |
|---|---|---|
| BotDetector and its use in RedirectController | IMPLEMENT | design approval |
| Tests for bot and human visits | TEST | design approval |
| Release note on changed click numbers | DOCUMENT | design approval |

Assumptions:

- A bot names itself in its User-Agent
- Clicks already stored are not corrected

Out of scope:

- Detecting bots that pretend to be browsers

## Executed graph

```mermaid
flowchart TD
  requirement["requirement<br/>SUCCEEDED"]
  codebase_analysis["codebase-analysis<br/>SUCCEEDED"]
  work_plan["work-plan<br/>SUCCEEDED"]
  design["design<br/>SUCCEEDED"]
  design_approval{{"design-approval<br/>SUCCEEDED"}}
  task_bot_filter["task:bot-filter<br/>SUCCEEDED"]
  task_bot_tests["task:bot-tests<br/>SUCCEEDED"]
  task_bot_docs["task:bot-docs<br/>SUCCEEDED"]
  integration["integration<br/>SUCCEEDED"]
  test_run["test-run<br/>SUCCEEDED"]
  policy_review["policy-review<br/>SUCCEEDED"]
  release_readiness["release-readiness<br/>SUCCEEDED"]
  release_approval{{"release-approval<br/>SUCCEEDED"}}
  release["release<br/>SUCCEEDED"]
  requirement --> codebase_analysis
  codebase_analysis --> work_plan
  requirement --> work_plan
  codebase_analysis --> design
  requirement --> design
  work_plan --> design
  design --> design_approval
  work_plan --> design_approval
  design_approval --> task_bot_filter
  design_approval --> task_bot_tests
  design_approval --> task_bot_docs
  design_approval --> integration
  task_bot_docs --> integration
  task_bot_filter --> integration
  task_bot_tests --> integration
  integration --> test_run
  integration --> policy_review
  policy_review --> release_readiness
  test_run --> release_readiness
  integration --> release_approval
  release_readiness --> release_approval
  integration --> release
  release_approval --> release
```

Hexagons are human checkpoints.

## Design

A new BotDetector looks at the User-Agent. RedirectController asks it before recording a click. Storage and reports do not change.

API changes:

- None. totalClicks no longer includes bots

| Decision | Because | Rejected |
|---|---|---|
| Decide before the click is queued | Bot traffic then uses no queue space and no storage | Store a bot flag and filter in every report, which needs a migration |
| Count a visitor without User-Agent as a person | Missing data is not evidence of a bot | Dropping such clicks |

| Risk | Mitigation |
|---|---|
| The redirect path is the busiest code and a fault here breaks every link | The existing redirect tests run against the change |
| Click numbers drop on release day | Call it out in the release notes |

## Artifacts

- `docs/click-counting.md`
- `src/main/java/com/assessment/urlshortener/analytics/BotDetector.java`
- `src/main/java/com/assessment/urlshortener/redirect/RedirectController.java`
- `src/test/java/com/assessment/urlshortener/redirect/BotClickTest.java`

94 changed lines. Authors:

- BotDetector and its use in RedirectController, by `playbook-author`: The first draft failed on requests without a User-Agent, which the existing redirect tests send. A missing header now counts as a person
- Tests for bot and human visits, by `playbook-author`: Covers both sides of the rule
- Release note on changed click numbers, by `playbook-author`: Readers of the reports will notice the drop

Apply: `git apply --directory=url-shortener runs/20261221-231744-824-brownfield/change.patch`

Undo: `git apply --reverse --directory=url-shortener runs/20261221-231744-824-brownfield/change.patch`

## Validation

| Check | Result | Evidence |
|---|---|---|
| All tests pass | pass | 44 tests, 0 failed, 0 skipped |
| No policy violations | pass | 8 rules checked, risk MEDIUM |
| Known bots are redirected but not counted | pass | BotClickTest.redirectsBotsWithoutCountingThem |
| People are still counted | pass | BotClickTest.stillCountsPeople |
| Requests without a User-Agent still work | pass | RedirectTest.countsVisitsButNotHeadRequests |

## Human decisions

| Checkpoint | Decision | By | Reviewed content |
|---|---|---|---|
| design-approval | approved | demo-reviewer (automatic) | `c8f1cdc9b5b8` |
| release-approval | approved | demo-reviewer (automatic) | `cd6c06e56706` |

## Problems and how the run reacted

| # | Event | Stage | Details |
|---|---|---|---|
| 24 | ATTEMPT_FAILED | test-run | attempt: 1; error: Build or tests failed: RedirectTest.countsVisitsButNotHeadRequests:66 ? Servlet Request processing failed: java.lang.NullPointerException: Cannot invoke "java.lang.CharSequence.length()" because "this.text" is null; retry: false |
| 26 | ROLLED_BACK | test-run | redo: task:bot-docs,task:bot-filter,task:bot-tests |
| 33 | INVALIDATED | integration | reason: upstream output changed |
| 36 | INVALIDATED | policy-review | reason: upstream output changed |

## Reliability

| Measure | Value |
|---|---|
| Stage success rate | 95% (19 of 20) |
| Retries / fallbacks / rollbacks | 0 / 0 / 1 |
| Stages redone because inputs changed | 2 |
| Mean time to recover | 18.3 s |
| End to end | 66.6 s, of which waiting for people 0.0 s |
| Audit log | 46 events, intact |
