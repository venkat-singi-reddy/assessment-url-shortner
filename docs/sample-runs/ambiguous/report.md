# Run 20261221-231744-816-ambiguous

**Status:** SUCCEEDED

**Requirement:** Make the short links safer

## Requirement understanding

- Kind: ambiguous
- Engineering problem: To be settled by a person: What should make the links safer?
- Open question: What should make the links safer? "Safer" can mean where links lead or how long they live. These are different features with different side effects.
  - `block-hosts`: Refuse links to host names on a block list
  - `limit-lifetime`: Let links expire by default, so forgotten ones cannot be misused
  - **Answer:** `block-hosts` by demo-reviewer

## Impact on the codebase

30 source files analysed, 7 endpoints.

| Component | Why |
|---|---|
| `LinkController` | changed or used directly |
| `RedirectController` | changed or used directly |

## Work plan

Goal: Refuse short links to host names on a configurable block list, for new and existing links

| Task | Role | Depends on |
|---|---|---|
| BlockedHosts component | IMPLEMENT | design approval |
| Enforce the list on create, edit and redirect | IMPLEMENT | block-check |
| Tests for create, edit and redirect | TEST | design approval |
| Operator guide for the block list | DOCUMENT | design approval |

Assumptions:

- Operators maintain the list; no external reputation service is used
- The list is empty by default, so nothing changes until it is filled

Out of scope:

- Following redirects of the target site
- A screen for editing the list

## Executed graph

```mermaid
flowchart TD
  requirement["requirement<br/>SUCCEEDED"]
  clarification{{"clarification<br/>SUCCEEDED"}}
  codebase_analysis["codebase-analysis<br/>SUCCEEDED"]
  work_plan["work-plan<br/>SUCCEEDED"]
  design["design<br/>SUCCEEDED"]
  design_approval{{"design-approval<br/>SUCCEEDED"}}
  task_block_check["task:block-check<br/>SUCCEEDED"]
  task_block_enforce["task:block-enforce<br/>SUCCEEDED"]
  task_block_tests["task:block-tests<br/>SUCCEEDED"]
  task_block_docs["task:block-docs<br/>SUCCEEDED"]
  integration["integration<br/>SUCCEEDED"]
  test_run["test-run<br/>SUCCEEDED"]
  policy_review["policy-review<br/>SUCCEEDED"]
  release_readiness["release-readiness<br/>SUCCEEDED"]
  release_approval{{"release-approval<br/>SUCCEEDED"}}
  release["release<br/>SUCCEEDED"]
  requirement --> clarification
  clarification --> codebase_analysis
  requirement --> codebase_analysis
  clarification --> work_plan
  codebase_analysis --> work_plan
  requirement --> work_plan
  clarification --> design
  codebase_analysis --> design
  requirement --> design
  work_plan --> design
  design --> design_approval
  work_plan --> design_approval
  design_approval --> task_block_check
  design_approval --> task_block_enforce
  task_block_check --> task_block_enforce
  design_approval --> task_block_tests
  design_approval --> task_block_docs
  design_approval --> integration
  task_block_check --> integration
  task_block_docs --> integration
  task_block_enforce --> integration
  task_block_tests --> integration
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

A new BlockedHosts component reads app.blocked-hosts. The link and redirect controllers ask it before accepting or following a URL.

API changes:

- POST and PATCH /api/v1/links return 400 for blocked hosts
- GET /{code} returns 400 when the target is blocked

| Decision | Because | Rejected |
|---|---|---|
| Check on redirect too | A host is often found to be harmful after links to it exist | Checking only on creation |
| Match subdomains | login.evil.example is as harmful as evil.example | Exact match only |

| Risk | Mitigation |
|---|---|
| A blocked host can be hidden behind another shortener | Documented limitation |
| Blocking a shared host cuts off innocent links | Links are kept, not deleted, so unblocking restores them |

## Artifacts

- `docs/blocked-hosts.md`
- `src/main/java/com/assessment/urlshortener/link/BlockedHosts.java`
- `src/main/java/com/assessment/urlshortener/link/LinkController.java`
- `src/main/java/com/assessment/urlshortener/redirect/RedirectController.java`
- `src/test/java/com/assessment/urlshortener/link/BlockedHostsTest.java`

138 changed lines. Authors:

- BlockedHosts component, by `playbook-author`: One component owns the rule
- Enforce the list on create, edit and redirect, by `playbook-author`: Every path that accepts or follows a URL is covered
- Tests for create, edit and redirect, by `playbook-author`: One test per acceptance criterion
- Operator guide for the block list, by `playbook-author`: Operators own the list

Apply: `git apply --directory=url-shortener runs/20261221-231744-816-ambiguous/change.patch`

Undo: `git apply --reverse --directory=url-shortener runs/20261221-231744-816-ambiguous/change.patch`

## Validation

| Check | Result | Evidence |
|---|---|---|
| All tests pass | pass | 45 tests, 0 failed, 0 skipped |
| No policy violations | pass | 8 rules checked, risk MEDIUM |
| New links to a blocked host or its subdomains are refused | pass | BlockedHostsTest.refusesNewLinksToBlockedHosts |
| An edit cannot point a link at a blocked host | pass | BlockedHostsTest.refusesEditsToBlockedHosts |
| Existing links stop redirecting once their host is blocked | pass | BlockedHostsTest.stopsExistingLinksToBlockedHosts |

## Human decisions

| Checkpoint | Decision | By | Reviewed content |
|---|---|---|---|
| design-approval | approved | demo-reviewer | `6ee44d171429` |
| release-approval | approved | demo-reviewer | `df2a64ce6894` |

## Problems and how the run reacted

| # | Event | Stage | Details |
|---|---|---|---|
| 8 | INVALIDATED | clarification | reason: upstream output changed |
| 19 | INVALIDATED | clarification | reason: upstream output changed |
| 21 | INVALIDATED | codebase-analysis | reason: upstream output changed |
| 24 | INVALIDATED | work-plan | reason: upstream output changed |
| 27 | PLANNED |  | removed task:lifetime-code,task:lifetime-docs,task:lifetime-tests; added task:block-check,task:block-docs,task:block-enforce,task:block-tests |
| 28 | INVALIDATED | design | reason: upstream output changed |
| 31 | INVALIDATED | design-approval | reason: upstream output changed |

## Reliability

| Measure | Value |
|---|---|
| Stage success rate | 100% (20 of 20) |
| Retries / fallbacks / rollbacks | 0 / 0 / 0 |
| Stages redone because inputs changed | 6 |
| Mean time to recover | no failure to recover from |
| End to end | 51.8 s, of which waiting for people 3.6 s |
| Audit log | 56 events, intact |
