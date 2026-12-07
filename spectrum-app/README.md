# spectrum-app

Go back to the [Main README](../README.md#how-to-run-locally).

This project uses Quarkus, the Supersonic Subatomic Java Framework.

## Application configuration

[AppConfig](src/main/java/edu/ukma/ssdm/teamspectrum/config/AppConfig.java) is an immutable record created and validated at startup by
[AppConfigProducer](src/main/java/edu/ukma/ssdm/teamspectrum/config/AppConfigProducer.java). It contains `JwtConfig`, `DbConfig` and `BookingConfig`; database settings contain
`RetryConfig`. These nested records are also available for constructor injection:

```java
import edu.ukma.ssdm.teamspectrum.config.AppConfig.JwtConfig;

public TokenFactoryImpl(JwtConfig config) {
    this.config = config;
}
```

JWT lifetime and database timeouts use `PositiveDuration`. Retry delay, jitter and
maximum delay use `NonNegativeDuration`, allowing zero. Unwrap with `.value()` when
calling APIs that accept `Duration`; `DbConfig.queryTimeoutSeconds()` converts the
query timeout for jOOQ. JWT lifetime and query timeout must be at least one second;
the transaction timeout must fit PostgreSQL's integer millisecond range.

Configure values in [application.properties](src/main/resources/application.properties) under `app.jwt.*`
and `app.db.*`, with booking infrastructure under `app.booking.*`, or override them through Quarkus configuration sources. For example,
`APP_DB_QUERY_TIMEOUT_SECONDS=8` and `APP_DB_RETRY_MAX_RETRIES=2` override their
defaults. The JWT secret still comes from `JWT_SECRET`.

Defaults are a 15-minute JWT lifetime, a 5-second query timeout, a 10-second
transaction timeout, and three retries with a 200 ms initial delay, 100 ms jitter,
and exponential backoff (factor 2, capped at 1000 ms).


## Booking backend

See the [booking design](../docs/architecture/booking-design.md) for lifecycle, locking,
expiration and deferred features. The API is `/v1/api/bookings`; hotel policy is managed
by ADMIN at `/v1/api/hotels/{hotelId}/booking-settings` (GET/PUT). For example:

```json
{"pendingBookingExpiration":"PT24H","checkInTime":"15:00","timeZone":"Europe/Kyiv"}
```

Policy is persisted per hotel and snapshotted into new bookings. Application settings
under `app.booking.*` control scheduler frequency and transaction contention limits only.
The booking expiration scheduler runs a sweep every 60 seconds by default. Set
`app.booking.expiration-interval=30s` in `application.properties` or start the app
with `APP_BOOKING_EXPIRATION_INTERVAL=30s` to change the periodic sweep interval.
The scheduler keeps no work state in memory. All domain timestamps use an injectable
`Clock`, permitting deadline tests without sleeps.

Booking and hotel settings services delegate to repositories. Dedicated factories parse
requests into commands and settings; expected failures use sealed results. Booking writes
require `Content-Type: application/json`, even for approval or cancellation without a body.
Cancellation can also send `{"reason":"Plans changed"}`.

Inventory retries use CDI fault-tolerance annotations around a fresh transaction per attempt.
The default budget is ten seconds and the lock timeout is one second. SQL timeouts use the
remaining budget; exponential backoff can delay return by one configured delay plus jitter
after that budget, without starting another database attempt.

Run large acceptance scenarios separately: `mvnw.cmd -B test -Dgroups=acceptance`.
For ordinary integration tests use `mvnw.cmd -B test -Dgroups=integration -DexcludedGroups=acceptance`.
The 100-concurrent-request test is deferred.

## Health checks

`GET /q/health/ready` checks database connectivity by executing `SELECT 1` through
the JDBC connection pool. The validation query has a five-second timeout. The
endpoint returns HTTP 200 with status `UP` when the database responds, or HTTP 503
with status `DOWN` when validation fails.

`GET /q/health/live` provides liveness independently of database availability.
`GET /q/health` combines all health checks.

## Running the application in dev mode

You can run your application in dev mode that enables live coding using:

```shell script
./mvnw quarkus:dev
```

> **_NOTE:_**  Quarkus now ships with a Dev UI, which is available in dev mode only at <http://localhost:8080/q/dev/>.

## Packaging and running the application

The application can be packaged using:

```shell script
./mvnw package
```

It produces the `quarkus-run.jar` file in the `target/quarkus-app/` directory.
Be aware that it’s not an _über-jar_ as the dependencies are copied into the `target/quarkus-app/lib/` directory.

The application is now runnable using `java -jar target/quarkus-app/quarkus-run.jar`.

If you want to build an _über-jar_, execute the following command:

```shell script
./mvnw package -Dquarkus.package.jar.type=uber-jar
```

The application, packaged as an _über-jar_, is now runnable using `java -jar target/*-runner.jar`.

## Creating a native executable

You can create a native executable using:

```shell script
./mvnw package -Dnative
```

Or, if you don't have GraalVM installed, you can run the native executable build in a container using:

```shell script
./mvnw package -Dnative -Dquarkus.native.container-build=true
```

You can then execute your native executable with: `./target/spectrum-app-1.0.0-SNAPSHOT-runner`

If you want to learn more about building native executables, please consult <https://quarkus.io/guides/maven-tooling>.

## Regenerating jOOQ sources

The generated jOOQ classes are checked into `src/generated/java`, so normal builds do not need a
database connection during compilation. When database migrations change, update the generated
classes against the local development database with:

```shell script
./mvnw -Pgenerate-jooq generate-sources
```

On Windows, use `mvnw.cmd -Pgenerate-jooq generate-sources`. This profile runs the Flyway migration
and jOOQ code generation against the database configured by `jooq.codegen.*` in `pom.xml` (by
default, the local `spectrum` database on port `5433`). Review and commit the resulting changes in
`src/generated/java` along with the migration changes. Do not point this code-generation profile at
the production database.

## Provided Code

### REST

Easily start your REST Web Services

[Related guide section...](https://quarkus.io/guides/getting-started-reactive#reactive-jax-rs-resources)
