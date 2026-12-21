# Run 20261221-231744-808-greenfield

**Status:** SUCCEEDED

**Requirement:** Let API clients shorten many URLs with one call

## Requirement understanding

- Kind: greenfield
- Engineering problem: Offer one API call that shortens many URLs and reports the result for each of them

## Impact on the codebase

30 source files analysed, 7 endpoints.

| Component | Why |
|---|---|
| `LinkController` | depends on LinkService |
| `LinkService` | changed or used directly |
| `PublicUrl` | changed or used directly |
| `RedirectController` | depends on LinkService |

## Work plan

Goal: Offer one API call that shortens many URLs and reports the result for each of them

| Task | Role | Depends on |
|---|---|---|
| Request, result and controller for bulk creation | IMPLEMENT | design approval |
| API tests for bulk creation | TEST | design approval |
| API guide for bulk creation | DOCUMENT | design approval |

Assumptions:

- 50 URLs per call are enough
- Custom codes and expiry dates are not needed in bulk

Out of scope:

- File upload
- Asynchronous processing

## Executed graph

```mermaid
flowchart TD
  requirement["requirement<br/>SUCCEEDED"]
  codebase_analysis["codebase-analysis<br/>SUCCEEDED"]
  work_plan["work-plan<br/>SUCCEEDED"]
  design["design<br/>SUCCEEDED"]
  design_approval{{"design-approval<br/>SUCCEEDED"}}
  task_bulk_api["task:bulk-api<br/>SUCCEEDED"]
  task_bulk_tests["task:bulk-tests<br/>SUCCEEDED"]
  task_bulk_docs["task:bulk-docs<br/>SUCCEEDED"]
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
  design_approval --> task_bulk_api
  design_approval --> task_bulk_tests
  design_approval --> task_bulk_docs
  design_approval --> integration
  task_bulk_api --> integration
  task_bulk_docs --> integration
  task_bulk_tests --> integration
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

A new controller calls the existing LinkService once per URL. Existing classes do not change.

API changes:

- POST /api/v1/links/bulk with {"urls": [..]} returns 200 and one result per URL

| Decision | Because | Rejected |
|---|---|---|
| Report partial success per URL | One typo should not discard 49 good URLs | All-or-nothing transaction |
| Reuse LinkService.create | Validation and collision retry stay in one place | Batch insert that bypasses the service |

| Risk | Mitigation |
|---|---|
| Bulk calls get around the creation limit, because one call counts once | At most 50 URLs per call; weigh the limit by URL count before opening the API to the public |
| A repeated call creates duplicate links | Documented; an idempotency key would be the next step |

## Artifacts

- `docs/bulk-create.md`
- `src/main/java/com/assessment/urlshortener/link/BulkCreateController.java`
- `src/main/java/com/assessment/urlshortener/link/BulkCreateRequest.java`
- `src/main/java/com/assessment/urlshortener/link/BulkCreateResult.java`
- `src/test/java/com/assessment/urlshortener/link/BulkCreateApiTest.java`

132 changed lines. Authors:

- Request, result and controller for bulk creation, by `playbook-author`: New files only, so existing behavior cannot change
- API tests for bulk creation, by `playbook-author`: One test per acceptance criterion
- API guide for bulk creation, by `playbook-author`: Shows partial success, which callers must handle

Apply: `git apply --directory=url-shortener runs/20261221-231744-808-greenfield/change.patch`

Undo: `git apply --reverse --directory=url-shortener runs/20261221-231744-808-greenfield/change.patch`

## Validation

| Check | Result | Evidence |
|---|---|---|
| All tests pass | pass | 45 tests, 0 failed, 0 skipped |
| No policy violations | pass | 8 rules checked, risk LOW |
| Every valid URL gets a short link, in request order | pass | BulkCreateApiTest.shortensEveryUrlInOrder |
| An invalid URL does not stop the others | pass | BulkCreateApiTest.reportsInvalidUrlsWithoutStoppingTheOthers |
| Empty and oversized requests are refused | pass | BulkCreateApiTest.refusesEmptyAndOversizedRequests |

## Human decisions

| Checkpoint | Decision | By | Reviewed content |
|---|---|---|---|
| design-approval | approved | demo-reviewer (automatic) | `581a4ebea50d` |
| release-approval | approved | demo-reviewer (automatic) | `90581e4cccae` |

## Problems and how the run reacted

| # | Event | Stage | Details |
|---|---|---|---|
| 6 | ATTEMPT_FAILED | codebase-analysis | attempt: 1; error: Injected fault; retry: true |

## Reliability

| Measure | Value |
|---|---|
| Stage success rate | 100% (14 of 14) |
| Retries / fallbacks / rollbacks | 1 / 0 / 0 |
| Stages redone because inputs changed | 0 |
| Mean time to recover | 0.6 s |
| End to end | 48.6 s, of which waiting for people 0.0 s |
| Audit log | 31 events, intact |
