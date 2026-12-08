# Spectrum-project

[![CI](https://github.com/ukma-fin-ssdm-2026/Spectrum-project/actions/workflows/ci.yml/badge.svg)](https://github.com/ukma-fin-ssdm-2026/Spectrum-project/actions/workflows/ci.yml)
[![SonarQube Cloud](https://github.com/ukma-fin-ssdm-2026/Spectrum-project/actions/workflows/sonar.yml/badge.svg)](https://github.com/ukma-fin-ssdm-2026/Spectrum-project/actions/workflows/sonar.yml)

Service deployed at `https://spectrum-app-manual.onrender.com`

See [Request examples](docs/api/curl-requests.md)

## Team

**Spectrum team**

| Member   | GitHub                                                           | Role(s)                                                                         |
|----------|------------------------------------------------------------------|---------------------------------------------------------------------------------|
| Данило   | [@Demon4ort](https://github.com/Demon4ort)                       | CI Maintainer, Requirements Lead, FR Lead, Quality Lead                         |
| Вероніка | [@VeronikaGovorischeva](https://github.com/VeronikaGovorischeva) | Repo Maintainer, Traceability Lead, Documentation Lead (requirements artifacts) |
| Павло    | [@FalsePromisee](https://github.com/FalsePromisee)               | Issue Tracker Lead                                                              |
| Роман    | [@Roman19122006](https://github.com/Roman19122006)               | Documentation Lead (README, team charter), Project Brief Lead                   |

Roles are described in the [Team charter](TeamCharter.md); the task process is described in
[Task workflow](docs/process/task-workflow.md).


### Team charter document:

[Team charter](TeamCharter.md)

## Requirements artefacts:

- [Project Description](./Project-Description.md)
- [Requirements](docs/requirements/requirements.md)
- [User stories](docs/requirements/user-stories.md)
- [Requirements traceability matrix](docs/requirements/rtm.md)

## Architecture:

- [High-Level Design](docs/architecture/high-level-design.md)
- [Data model](docs/architecture/data-model.md)
- [Threat model (STRIDE)](docs/architecture/threat-model.md)
- [Traceability matrix](docs/architecture/traceability-matrix.md)
- Architecture decisions: [ADR-001](docs/architecture/decisions/ADR-001.md) (architectural
  style), [ADR-002](docs/architecture/decisions/ADR-002.md) (data storage),
  [ADR-003](docs/architecture/decisions/ADR-003.md) (preventing double bookings)

### Diagrams:

- [Deployment diagram](docs/architecture/uml/deployment_diagram.puml)
- [Component diagram](docs/architecture/uml/component_diagram.puml)
- [Sequence diagram](docs/architecture/uml/sequence_diagram.puml)
- [Data model diagram](docs/architecture/uml/data_model.puml)

### API:

- [API design](docs/api/api-design.md)
- [API quality attributes](docs/api/quality-attributes.md)
- [OpenAPI specification](docs/api/openapi.yaml) (generated from the code)
- [API documentation on GitHub Pages](https://ukma-fin-ssdm-2026.github.io/Spectrum-project/)
  (Swagger UI)
- API source code: [`spectrum-app/src/main/java/edu/ukma/ssdm/teamspectrum/api`](spectrum-app/src/main/java/edu/ukma/ssdm/teamspectrum/api)
- Swagger UI when running locally: `http://localhost:8080/api-docs`

### Web client:

The web client is a React app (Vite, TypeScript) in
[`spectrum-app/src/main/webui`](spectrum-app/src/main/webui). The Maven build downloads Node,
builds the client into `target/classes/META-INF/resources` and runs its tests, so the
application serves it from `/` (`http://localhost:8080/` locally) and it is deployed together
with the API.

- **Everyone:** hotel search with filters, sorting and pages; hotel page with its rooms.
- **Accounts:** registration and login; worker registration from an invitation link
  (`/register/worker/?token=...`). The auth cookie is `HttpOnly`, so the client asks
  `GET /v1/api/session` who is logged in, and `DELETE /v1/api/session` logs out.
- **Worker and admin:** create a hotel, add and edit rooms. **Admin:** create worker invitations.
- **Bookings:** the client turns booking on by itself when the OpenAPI spec has a
  `/v1/api/bookings` collection with `POST`.
- Forms are checked in Ukrainian before sending, and API validation errors are shown next to
  the fields. Dates are typed as `дд.мм.рррр`.

Development with hot reload: run the API (`./mvnw quarkus:dev`), then in `src/main/webui` run
`npm install` and `npm run dev` and open `http://localhost:5173`; Vite proxies `/v1` and
`/api-docs` to port 8080. Client tests: `npm test`. To skip the client in a Maven build, add
`-Dskip.npm -Dskip.installnodenpm`.

To log in as an administrator locally, start the app with `BOOTSTRAP_ADMIN_ENABLED=true`,
`BOOTSTRAP_ADMIN_EMAIL` and `BOOTSTRAP_ADMIN_PASSWORD`; the account is created at startup.
Invitation links use `WORKER_REGISTRATION_URL` (default
`http://localhost:8080/register/worker/`); keep the trailing slash.

AI usage: the web client, its tests and the session endpoint were drafted with an LLM
(Claude Code); the client tests and the backend tests run in the Maven build, and the flows
were checked by hand in the browser (search, sorting, login as admin, client and worker,
invitation, hotel and room creation, validation errors).

### Testing:

- [Test coverage report](docs/testing/coverage/index.html)
- [Debugging log](docs/testing/debugging-log.md)
- [Testing strategy](docs/testing/testing-strategy.md)
- [Testing plan](docs/validation/test-plan.md)
- [Review log](docs/validation/review-log.md)

### Code quality:

- [Implementation progress](docs/code-quality/progress.md)
- [Static analysis](docs/code-quality/static-analysis.md)
- [Code review report](docs/code-quality/review-report.md)

### Refactoring:

- [SonarCloud report](docs/refactoring/sonarcloud-report.md)

### Reliability:

- [Reliability report](docs/reliability/reliability-report.md)
- [Scavenger hunt](docs/reliability/scavenger-hunt.md)

### CI/CD metrics:

- [DORA summary](docs/ci-cd/dora-summary.md)
- [Raw run data](docs/ci-cd/metrics-raw.md)
- [Evidence](docs/ci-cd/evidence/)


### How to run locally:

#### Prerequisites:

- **JDK 21+** (check with `java -version`)
- Docker

The app uses PostgreSQL in Docker Compose.

```bash 
  cd spectrum-app 
  docker compose up -d 
  docker compose ps
```

App expects next env variables to be provided:

- DB_URL="jdbc:postgresql://localhost:5433/spectrum"
- DB_USERNAME="spectrum"
- DB_PASSWORD="spectrum"
- JWT_SECRET="local-dev-only-secret-change-this-123456"
- JAVA_TOOL_OPTIONS="-Duser.timezone=Europe/Kyiv"

**Linux / macOS**

```shell
export DB_URL="jdbc:postgresql://localhost:5433/spectrum" 
export DB_USERNAME="spectrum" 
export DB_PASSWORD="spectrum" 
export JWT_SECRET="local-dev-only-secret-change-this-123456" 
export JAVA_TOOL_OPTIONS="-Duser.timezone=Europe/Kyiv"
cd spectrum-app
./mvnw quarkus:dev
```

> If you get `Permission denied`, make the wrapper executable first: `chmod +x mvnw`

**Windows (Command Prompt)**

```bat
set DB_URL=jdbc:postgresql://localhost:5433/spectrum 
set DB_USERNAME=spectrum 
set DB_PASSWORD=spectrum 
set JWT_SECRET=local-dev-only-secret-change-this-123456 
set JAVA_TOOL_OPTIONS=-Duser.timezone=Europe/Kyiv

cd spectrum-app
mvnw quarkus:dev
```

**Windows (PowerShell)**

```powershell
$env:DB_URL = "jdbc:postgresql://localhost:5433/spectrum" 
$env:DB_USERNAME = "spectrum" 
$env:DB_PASSWORD = "spectrum" 
$env:JWT_SECRET = "local-dev-only-secret-change-this-123456" 
$env:JAVA_TOOL_OPTIONS = "-Duser.timezone=Europe/Kyiv"
cd spectrum-app
.\mvnw quarkus:dev
```

#### Administrator and worker accounts

Registration creates `CLIENT` accounts only. To try the worker and administrator scenarios
locally, set these variables before `quarkus:dev`; the administrator is created at startup
if no administrator exists yet:

```sh
export BOOTSTRAP_ADMIN_ENABLED=true
export BOOTSTRAP_ADMIN_EMAIL="admin@example.com"
export BOOTSTRAP_ADMIN_PASSWORD="local-admin-password-123"
```

Then log in as the administrator, create an invitation with
`POST /v1/api/admin/worker-invitations` (`{"email": "worker@example.com"}`) and open the
returned `registrationUrl` (or send its token to `POST /v1/auth/register/worker` with a
password) to create a worker. The link uses `WORKER_REGISTRATION_URL`
(default `http://localhost:8080/register/worker`). See [API design](docs/api/api-design.md).

### Code Formatting

The project uses [Spotless](https://github.com/diffplug/spotless/tree/main/plugin-maven)
to keep the code consistently formatted. Run it before committing.

| Goal                               | Linux / macOS           | Windows (CMD)             | Windows (PowerShell)    |
|------------------------------------|-------------------------|---------------------------|-------------------------|
| Format the code (fix in place)     | `./mvnw spotless:apply` | `mvnw.cmd spotless:apply` | `.\mvnw spotless:apply` |
| Check formatting only (no changes) | `./mvnw spotless:check` | `mvnw.cmd spotless:check` | `.\mvnw spotless:check` |

### Static analysis

The project uses [SpotBugs](https://spotbugs.github.io/)
with [Find Security Bugs](https://find-sec-bugs.github.io/).

| Linux / macOS           | Windows (CMD)             | Windows (PowerShell)    |
|-------------------------|---------------------------|-------------------------|
| `./mvnw spotbugs:check` | `mvnw.cmd spotbugs:check` | `.\mvnw spotbugs:check` |

### Pre-commit

Pre-commit runs Spotless, SpotBugs, and Gitleaks before each commit. Install Python 3,
then install the `pre-commit` package and Git hook once after cloning the repository.

The Maven hooks need `DB_PASSWORD` for database-backed code generation. To provide it
without setting a system or user environment variable, create a repository-root `.env`
file (it is ignored by Git) containing:

```dotenv
DB_PASSWORD=spectrum
```

Start the local PostgreSQL service before committing. The Maven hook wrapper reads
`DB_PASSWORD` from `.env`; an already-set process environment variable takes precedence.

**Linux / macOS**

```shell
python3 -m pip install --user pre-commit
python3 -m pre_commit install
```

**Windows (PowerShell)**

```powershell
py -m pip install --user pre-commit
py -m pre_commit install
```

Run all hooks against every tracked file (for example, after installing or updating the
hooks):

**Linux / macOS**

```shell
python3 -m pre_commit run --all-files
```

**Windows (PowerShell)**

```powershell
py -m pre_commit run --all-files
```

After `pre-commit install` has been run in a clone, the hooks run automatically on each
`git commit`.
