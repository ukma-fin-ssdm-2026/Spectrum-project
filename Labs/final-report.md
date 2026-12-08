# Final report: Spectrum

Go back to the [Main README](../README.md).

> State of 08.12.2026, release `v0.4.0`.

## 1. Project

Spectrum is a web-based hotel room booking system. Clients search hotels by location, dates,
price, rating and amenities, open a hotel's page with its rooms and book a room; hotel workers
manage the rooms of their hotel and approve bookings; an administrator invites workers. Purpose,
scope and the acceptance criteria are in [Project-Description.md](../Project-Description.md).

**Team**

| Member   | GitHub                                                           | Roles                                                                           |
|----------|------------------------------------------------------------------|---------------------------------------------------------------------------------|
| Данило   | [@Demon4ort](https://github.com/Demon4ort)                       | CI Maintainer, Requirements Lead, FR Lead, Quality Lead                         |
| Вероніка | [@VeronikaGovorischeva](https://github.com/VeronikaGovorischeva) | Repo Maintainer, Traceability Lead, Documentation Lead                          |
| Павло    | [@FalsePromisee](https://github.com/FalsePromisee)               | Issue Tracker Lead                                                              |
| Роман    | [@Roman19122006](https://github.com/Roman19122006)               | Documentation Lead (README, team charter), Project Brief Lead                   |

## 2. What the system does now

Status against the acceptance criteria of [Project-Description.md](../Project-Description.md#5-acceptance-criteria)
and the [functional requirements](../docs/requirements/requirements.md):

| Acceptance criterion | Status | Notes |
|---|---|---|
| Account access | Done | Registration and login; passwords stored as bcrypt hashes (SEC-002); JWT in an `HttpOnly`, `Secure`, `SameSite=Lax` cookie; roles `CLIENT`, `WORKER`, `ADMIN` |
| Hotel and room discovery | Done | Search by city or district, price and rating ranges, amenities (AND), sorting, pages; with dates, only hotels and rooms free for the whole stay are shown, with the number of free rooms by type. The hotel price is the lowest price of its active rooms, converted to USD; the web client shows it in UAH, USD or EUR at the NBU rate. Hotel rating is not calculated (no reviews) |
| Booking | Done | A client requests a free active room for a future stay; the booking is `PENDING` and holds the room; a worker approves it; unapproved bookings expire after the hotel's setting (24 h by default). Price is stored with the booking. Overlaps are prevented by locking the room row and re-checking in one transaction with retries |
| Cancellation | Done | A client cancels their own booking before check-in, a worker at any time; the room is released and the booking keeps status `CANCELLED` with the reason |
| Room inventory | Partly | Create and edit rooms, activate and deactivate them (role `WORKER`); rooms with current or future bookings cannot be changed. Deleting rooms and the availability calendar are not done |
| Notifications | Not done | |
| Hotel ratings | Not done | |
| Worker permissions | Partly | An administrator invites workers with one-time links; the first administrator is created at startup; the administrator sets each hotel's check-in and check-out time, time zone and pending booking expiration. Per-hotel permissions (`PermissionGrant`) are not done |

**Web client.** A React application (Vite, TypeScript) served by the API from the
same origin: hotel search with a date range calendar and collapsible price (with NBU currency
conversion), rating and amenity filters; hotel page with rooms and booking; "My bookings" with
cancellation and, for workers, approval of bookings; login, registration and worker registration from an invitation; hotel and room
management with an amenity picker for workers; invitations for the administrator. All texts and
validation messages are in Ukrainian.

## 3. How to run and check

- **Deployed:** API and web client on Render, `https://spectrum-app-manual.onrender.com` (the free
  instance sleeps; the first request can take up to a minute). API documentation (Swagger UI) on
  [GitHub Pages](https://ukma-fin-ssdm-2026.github.io/Spectrum-project/).
- **Local:** Java 21 and Docker, then `./mvnw quarkus:dev` in `spectrum-app` (PostgreSQL starts
  through Dev Services); steps in the [README](../README.md#how-to-run-locally).
- **Accounts for the demo:** a client registers in the web client. The administrator is created
  at startup from `BOOTSTRAP_ADMIN_EMAIL` and `BOOTSTRAP_ADMIN_PASSWORD`
  ([README](../README.md#administrator-and-worker-accounts)); the administrator invites a worker,
  and the worker registers from the invitation link. Passwords are not stored in the repository;
  the team shows the accounts at the defense.
- **Demo scenario:** a client searches a city with dates and books a room → a worker approves the
  booking → the client sees it as approved and can cancel it.

## 4. Requirements and design

- **Requirements:** 14 user stories with Given/When/Then criteria, 27 functional requirements
  with MoSCoW priorities, non-functional requirements in five ISO 25010 characteristics
  ([requirements](../docs/requirements/requirements.md), [user stories](../docs/requirements/user-stories.md)).
- **Traceability:** [RTM](../docs/requirements/rtm.md) from stories to requirements and test
  cases, with the gaps listed; [traceability matrix](../docs/architecture/traceability-matrix.md)
  from requirements to design.
- **Design:** [high-level design](../docs/architecture/high-level-design.md) (client–server with
  an API gateway), PlantUML diagrams, [data model](../docs/architecture/data-model.md),
  [ADR-001](../docs/architecture/decisions/ADR-001.md), [ADR-002](../docs/architecture/decisions/ADR-002.md),
  [ADR-003](../docs/architecture/decisions/ADR-003.md) (preventing double bookings),
  STRIDE [threat model](../docs/architecture/threat-model.md).
- **API:** code-first OpenAPI ([openapi.yaml](../docs/api/openapi.yaml), regenerated by CI),
  [API design](../docs/api/api-design.md), [quality attributes](../docs/api/quality-attributes.md).

**Implementation.** Quarkus (Java 21) with an `api` layer (controllers, request validation,
mapping) and a `logic` layer (services, repositories); PostgreSQL with Flyway migrations and
jOOQ (generated sources committed); errors mapped to one JSON shape; validation messages in
English by default and in Ukrainian on request.

## 5. Quality evidence

- **CI:** the [CI workflow](../.github/workflows/ci.yml) runs formatting, unit, integration and
  reliability tests, SpotBugs and the coverage gate on every pull request and push to `main`;
  the required check is `checks`. Last green run on `main`:
  [run 48134450627](https://github.com/ukma-fin-ssdm-2026/Spectrum-project/actions/runs/48134450627).
- **Tests:** JUnit 5, tagged `unit`, `integration` (HTTP-level `@QuarkusTest` and repositories
  against PostgreSQL) and `reliability`; Vitest tests for the web client, run by the Maven build.
  Line coverage 95.1% ([JaCoCo report](../docs/testing/coverage/index.html)); the CI fails below
  70%. [Testing strategy](../docs/testing/testing-strategy.md), [debugging log](../docs/testing/debugging-log.md).
- **TDD:** red–green–refactor commit sequences in PR #60 and PR #67; tests committed before the
  fixes in PR #87 (hotel creation was open to everyone and no issued JWT could be verified).
- **Validation:** [test plan](../docs/validation/test-plan.md) with executable and planned test
  cases traced to requirements; peer review by another team and the AI-generated code review in
  the [review log](../docs/validation/review-log.md).
- **Static analysis:** Spotless (Google Java Style), SpotBugs with Find Security Bugs and gitleaks
  in pre-commit and CI; [static-analysis.md](../docs/code-quality/static-analysis.md) with threat
  T-01 and the password-in-log finding fixed in PR #81; [review report](../docs/code-quality/review-report.md).
- **Refactoring:** two rounds measured in SonarQube Cloud ([sonarcloud-report.md](../docs/refactoring/sonarcloud-report.md)):
  cognitive complexity 73 → 68 and Security Rating C → A in the first round; enum converter lookup
  and room factory cleanup with characterization tests in the second.
- **Releases:** [CHANGELOG.md](../CHANGELOG.md) in Keep a Changelog format; SemVer tags
  `v0.1.1`, `v0.2.0`, `v0.3.0`, `v0.3.1`, `v0.4.0` (bookings and the web client).
- **Reliability:** query and transaction timeouts, retries with backoff and jitter, readiness
  and liveness checks, `503` with `Retry-After` when the database is unavailable, bounded
  pagination, conflicts instead of false successes on concurrent inserts
  ([scavenger hunt](../docs/reliability/scavenger-hunt.md), [reliability report](../docs/reliability/reliability-report.md)).
- **Delivery metrics:** DORA for 24.10–14.11.2026 ([DORA summary](../docs/ci-cd/dora-summary.md)):
  7 deployments per week, median lead time 4.6 days (almost all of it waiting for review), change
  fail rate 0% in the period (38.9% over four weeks), recovery from the October incident 43.5 h.
- **Process:** GitHub issues, pull requests with a required review and the required CI check on
  `main`; [task workflow](../docs/process/task-workflow.md); team rules in
  [TeamCharter.md §8](../TeamCharter.md#8-code-quality-and-review-policy).

## 6. Use of AI

The rules are in [TeamCharter.md §9](../TeamCharter.md#9-ai-usage) and the course AI policy. Every artifact
made with an LLM has an "AI usage" note saying what was generated and how it was checked. In
code, tests were written before AI-generated implementations, AI output was reviewed in pull
requests, and AI-generated pull requests were reviewed with the five-point checklist (review
log). AI did not replace verification: numbers in documents were checked against the code,
reports and CI runs.

## 7. Who did what

Commit history and pull requests are on GitHub; the lines below summarise them.

- **Данило:** user stories and functional requirements (PR #2–#4); deployment and component
  diagrams, data model and HLD (PR #7, #11); team charter and code quality policy (PR #9, #10,
  #43); API skeleton and deployment workflows (PR #24, #26, #27); static analysis (PR #33);
  authentication (PR #40); hotels (PR #44); TDD and tests (PR #53–#62); CI with coverage
  (PR #64); initial test plan (PR #78); password logging fix (PR #81); PostgreSQL, Flyway and jOOQ
  (PR #84); rooms (PR #92); refactoring round 1 and the SonarQube Cloud report (PR #94, #96);
  deployment on Render (PR #99); reliability (PR #101, #104); worker invitations and the
  administrator bootstrap; bookings (PR #115); date pickers and the amenity picker in the web
  client (PR #116).
- **Вероніка:** requirements, user stories and RTM; STRIDE threat model and sequence diagram;
  code quality policy and static analysis report; TDD (PR #67); security fixes in PR #87; test
  plan update and review log (PR #86); refactoring round 2 and release 0.3.1 (PR #106); DORA
  metrics (PR #107); React web client and session endpoint (PR #111); Lab 9 fixes (PR #112);
  documentation updates (PR #113); booking approval and cancellation in the web client
  (PR #118); ADR-003 and booking traceability; this report.
- **Павло:** user stories for the hotel page and filters (commits `41cae04`, `ca2ca47`, September 2026).
- **Роман:** Project-Description.md (PR #17), README team section (PR #18), user story fixes
  (PR #20), traceability matrix and ADRs (PR #21).

## 8. Known limitations and next steps

- Notifications, hotel reviews and ratings, deleting rooms and the availability calendar are not
  done.
- Workers are not linked to hotels, so any worker can manage every hotel's rooms and bookings;
  per-hotel permissions (`PermissionGrant`) are the next step.
- A `PENDING` booking made less than the expiration time before check-in has no expiry and holds
  the room until a worker approves or cancels it.
- The hotel price is recalculated when a room of the hotel is created or edited, so hotels whose
  rooms were not changed since the release show no price, and the USD price follows exchange
  rates only at those moments. It depends on the external Frankfurter rate service; when it is
  unavailable, the price is not recalculated.
- Rooms with a current or future booking cannot be edited at all, even for amenities.
- The amenity picker in the web client expects an endpoint listing all amenities
  (`/v1/api/hotels/amenities`) that the API does not have yet, so it shows a placeholder list.
- SonarQube Cloud analysis fails with `403` because the token expired (only the course
  instructor can renew it); the last analyses are in the refactoring report.

### AI usage note

This report was drafted with an LLM (Claude Code) from the repository: documents, pull requests
and the CI workflow. Verification: the links, numbers and pull request numbers were checked
against the files, GitHub and the CI runs; the team reviewed the report in the pull request.
