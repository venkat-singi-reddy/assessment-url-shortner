# Implementation steps

The order in which the solution was built, and how each step was checked.

## URL shortener

1. **Schema.** `V1__create_links.sql` creates `short_link` and `click_event`. Hibernate runs in `validate` mode, so a mismatch stops the start.
2. **Rules for URLs and codes.** `UrlPolicy` and `CodeGenerator`, with unit tests for each refused kind of URL.
3. **Link service.** Create with collision retry, list, view, edit with version check, delete.
4. **REST API.** `LinkController` with separate `LinkSummary` (no original URL) and `LinkDetail` (with it). A test checks that the list response never contains the original URL.
5. **Redirect and analytics.** `RedirectController`, `ClickRecorder` with a bounded queue, `AnalyticsService`. Tests cover a full queue and a failing database.
6. **Protection.** Rate limit, security headers, problem documents for errors.
7. **Index page.** `index.html`, `app.js`, `app.css`. A browser test clicks through every action and takes the screenshots.

   *Found on the way:* the JSON library rejects a missing primitive `boolean`, so edits without `clearExpiry` failed. The API tests caught it.

## Orchestrator

8. **Engine.** Stage graph, parallel execution, gates, retry, fallback, rollback, safe stop, saved state.
9. **Governance.** Audit log with hash chain, change policy, metrics.
10. **Agents.** Requirement analyst, codebase analyst, planner, designer, authors, integrator, test runner, policy reviewer, release manager.
11. **Playbooks.** Bulk creation (greenfield), bot filter (brownfield), and block list or default lifetime (the two answers to the ambiguous requirement).
12. **Command line and report.**

    *Found on the way:* after a changed answer, a run could pause before it had re-checked the stages built on the old answer. A flow test caught it. The engine now looks at the graph again after every human decision.

## Evidence

13. **Scenario runs.** All three were run on the final code and saved in [sample-runs](sample-runs).
14. **Documentation.** Diagrams, README, [ASSESSMENT.md](../ASSESSMENT.md).

## Adding a playbook

1. Create `sdlc-orchestrator/src/main/resources/playbooks/<id>/playbook.json` and the files it refers to. Copy an existing playbook as a start.
2. Add the id to `playbooks/catalog.json`. For a vague word with several meanings, add a question there.
3. Name a test for every acceptance criterion. The release is blocked until that test has passed.
4. Add the requirement to `SdlcFlowTest.everyPlaybookAppliesToTheCurrentServiceAndPassesTheGates`.
5. When a change to the service moves code that a playbook edits, that test fails. Update the playbook's `find` text.
