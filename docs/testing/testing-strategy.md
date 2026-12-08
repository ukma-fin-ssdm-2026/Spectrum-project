## Testing strategy

Go back to the [Main README](../../README.md).

### Current state

Tests are JUnit 5 classes in `spectrum-app/src/test`, tagged by level so that CI can run each
level as a separate step:

| Tag           | Classes | What they test                                                                                                     |
|---------------|---------|--------------------------------------------------------------------------------------------------------------------|
| `unit`        | 26      | Services, factories, validation of request records, configuration, parameter converters (mocks, no database)        |
| `integration` | 11      | HTTP-level `@QuarkusTest` tests of every controller; repository tests against PostgreSQL (the `compose.yaml` service locally, a service container in CI) |
| `reliability` | 2       | Database timeouts and retries with injected failures; the response to a database timeout                            |

The test plan with the test case IDs is [test-plan.md](../validation/test-plan.md); the
reliability tests are described in the [reliability report](../reliability/reliability-report.md).

### Coverage summary

The [JaCoCo report](coverage/index.html) on `main` (`8ebf915`, 07.12.2026) shows **95.1%** of
lines, 92.7% of instructions and 73.3% of branches covered.

What is not covered, and why:

- `AdminBootstrap` (8 lines): the startup branches that create the administrator; they run
  once at startup with real configuration and are checked by starting the application.
- Generated methods of records and DTOs, such as `equals` and `hashCode` in
  [ValidationError](../../spectrum-app/src/main/java/edu/ukma/ssdm/teamspectrum/api/common/error/ValidationError.java).
- Classes that exist for the OpenAPI generation only, such as
  [HotelPageResponse](../../spectrum-app/src/main/java/edu/ukma/ssdm/teamspectrum/api/hotel/HotelPageResponse.java).
- Branches for database errors that need a real outage (most branches that are not covered).

To cover first: branches of `RoomRepositoryImpl` and `UserRepositoryImpl` that handle conflicts
and missing rows.

### Plans

- **Unit:** every service and every validated request record.
- **Integration:** every endpoint at HTTP level (status codes, bodies, errors) and every
  repository against PostgreSQL.
- **System and acceptance:** for each user story, the scenarios from its acceptance criteria,
  linked to the test cases in the [requirements traceability matrix](../requirements/rtm.md).
- **Quality attributes:** the k6 search load test for PERF-001 (TP-19: 20 virtual users,
  p95 at or below 2 s) before a release; the usability test for USB-001 (TP-21) when bookings
  exist; automated access-control checks for SEC-003 (TP-18). Described in
  [API quality attributes](../api/quality-attributes.md).

### CI/CD

The [CI workflow](../../.github/workflows/ci.yml) runs on every push and every pull request to
`main`, on the course's self-hosted runners, with a PostgreSQL service container. Its steps
run, in order: Spotless (`spotless:check`), unit tests (`-Dgroups=unit`), integration tests
(`-Dgroups=integration`), reliability tests (`-Dgroups=reliability`), SpotBugs and the coverage
gate (`spotbugs:check jacoco:check`). The `checks` job is a required check for merging into
`main`. SonarQube Cloud runs in a separate workflow ([sonar.yml](../../.github/workflows/sonar.yml)).

### Bonuses

#### Coverage gate in CI

- **What:** the JaCoCo `check` goal fails the build when line coverage of the whole
  application (`BUNDLE`) is below **70%** (`spectrum-app/pom.xml`, `jacoco-maven-plugin`,
  rule `LINE` / `COVEREDRATIO` / `0.70`).
- **Where it runs:** the step "Check static analysis and coverage" of the CI workflow
  (`.github/workflows/ci.yml`, `jacoco:check`) on every push and every pull request to `main`;
  the job is required for merging, so a pull request that lowers coverage below the threshold
  cannot be merged.
- **Why 70%:** the threshold was set in Lab 6 just below the coverage of that time (71%), so
  that coverage could not drop unnoticed without forcing unit tests for code covered at other
  levels. Coverage is now 95.1%; the threshold stays a floor, not a target.

#### AI usage

The **Plans** section and the first version of **Bonuses** were drafted with an LLM. The update of
07.12.2026 (current state, coverage figures, CI steps) was drafted with an LLM (Claude Code)
from the regenerated JaCoCo report, the test tags and `ci.yml`; the numbers were checked
against the report and the workflow.
