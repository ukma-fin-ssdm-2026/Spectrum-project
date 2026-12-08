# Reliability report

Go back to the [Main README](../../README.md).

## Issues and criticality

| Issue                                              | Category | Criticality and reason                                          | Current status                                                                              |
|----------------------------------------------------|----------|-----------------------------------------------------------------|---------------------------------------------------------------------------------------------|
| Queries without timeouts (users, hotels, rooms)    | E        | __High:__ blocked requests can exhaust threads                  | Fixed: five-second query and transaction timeouts, retries on reads                         |
| Unreachable database or timeout reported as 500    | E        | __High:__ a temporary outage looks like a bug                   | Fixed: `503` with `Retry-After: 5` and a message (`DatabaseErrorMapper`)                    |
| Hotel name conflict during concurrent insertion    | A, D     | __Medium:__ the client was told that the hotel was created      | Fixed: an insert that does nothing gives `409` instead of `201`                             |
| Registration ignores unsuccessful insertion        | D        | __High:__ token issued for an unpersisted user                  | Fixed: an insert that does nothing gives `409` and no token                                 |
| Room query enum conversion and error response      | C, A     | __Medium:__ invalid values receive misleading errors            | Fixed for `RoomSortBy` and `SortOrder`; `RoomType` and `RoomStatus` open                    |
| Pagination offset overflow (hotels and rooms)      | C, A     | __Medium:__ client input triggers `500`                         | Fixed: `page` is at most `Integer.MAX_VALUE / 100`; larger values get `400`                 |
| Total count and page read in separate statements   | D        | __Low:__ wrong page count under concurrent changes              | Open                                                                                        |

## Before/after and applied patterns

### Bounded database execution

All three repositories apply the same 5 seconds statement timeout and retry with backoff
on timeout exceptions.

#### Before:

```java
  public Optional<User> findByEmail(String email) {
    return dsl.selectFrom(USERS)
            .where(USERS.EMAIL.eq(email))
            .fetchOptional(UserRepositoryImpl::toUser);
}
```

After:

```java
private static final int QUERY_TIMEOUT_SECONDS = 5;

public Optional<User> findByEmail(String email) {
    return dsl.selectFrom(USERS)
            .where(USERS.EMAIL.eq(email))
            .queryTimeout(QUERY_TIMEOUT_SECONDS)
            .fetchOptional(UserRepositoryImpl::toUser);
}
```

### Validation at the API boundary

An [explicit parameter converter](../../spectrum-app/src/main/java/edu/ukma/ssdm/teamspectrum/api/common/param/EnumParamConverterProvider.java)
matches public
enum values and throws `BadRequestException` for unsupported values.

#### Before:

Existing enum declaration; no custom converter

```java

@QueryParam("sortBy")
RoomSortBy sortBy,
```

#### After:

Converter fragment

```java
    public E fromString(String value) {
    if (value == null) {
        return null;
    }

    return Arrays.stream(values)
            .filter(candidate -> candidate.toString().equals(value))
            .findFirst()
            .orElseThrow(
                    () ->
                            new BadRequestException(
                                    "Invalid value '%s' for %s. Allowed values: %s"
                                            .formatted(value, enumType.getSimpleName(), allowedValues())));
}

```

The provider registers only `RoomSortBy` and `SortOrder`.
Existing [RoomControllerTest](../../spectrum-app/src/test/java/edu/ukma/ssdm/teamspectrum/api/room/RoomControllerTest.java)
tests cover their valid values and HTTP 400 for `UNKNOWN`;

### Clear answer to temporary database failures

[DatabaseErrorMapper](../../spectrum-app/src/main/java/edu/ukma/ssdm/teamspectrum/api/common/error/DatabaseErrorMapper.java)
handles database exceptions that are left after the retries. A timeout (`DatabaseTimeoutPredicate`,
SQLState `57014`/`25P04`) or a lost connection (SQLState class `08`) is temporary, so the
client gets `503` with `Retry-After` and a message it can show. Any other database error is a
fault on our side and stays `500`, without details of the query.

#### Before:

```text
HTTP/1.1 500 Internal Server Error
```

#### After:

```java
    if (isTimeout.test(e)) {
      logger.warn("Database timeout", e);
      return unavailable(timeoutMessage);
    }
    if (isConnectionError(e)) {
      logger.warn("Database unavailable", e);
      return unavailable(unavailableMessage);
    }
    logger.error("Database error", e);
    return Response.serverError().build();
```

```text
HTTP/1.1 503 Service Unavailable
Retry-After: 5

{"message":"The database did not respond in time. Please try again later."}
```

### Insert that does nothing is a conflict

`HotelRepositoryImpl.add` and `UserRepositoryImpl.add` insert with `ON CONFLICT DO NOTHING`
and return `false` when the row already exists. The services ignored that value, so a
concurrent request with the same hotel name or email was answered as a success.

#### Before:

```java
    } else {
      repository.add(hotel);
      return new HotelMutationResult.Success(hotel);
    }
```

#### After:

```java
    // A concurrent request with the same name may insert first; then the insert does nothing.
    return repository.add(hotel)
        ? new HotelMutationResult.Success(hotel)
        : new HotelMutationResult.NameConflict();
```

`AuthServiceImpl.register` throws `EmailAlreadyRegisteredException` (`409`) in the same case
and issues no token.

### Bounded pagination

#### Before:

```java
    @QueryParam("page") @DefaultValue("0") @Min(0) int page,
```

#### After:

```java
    @QueryParam("page") @DefaultValue("0") @Min(0) @Max(maxPage) int page,
    ...
  /** The offset is page × limit, so a larger page would not fit into an int. */
  static final int maxPage = Integer.MAX_VALUE / maxLimit;
```

## Failure and recovery modes

| Resolved issue              | Fast or safe failure                                                                 | What the user sees                                                      | Recovery                                                                                                   |
|-----------------------------|--------------------------------------------------------------------------------------|-------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------|
| Query timeout               | Fast: the statement is cancelled after 5 s; a write rolls back its transaction       | `503`, `Retry-After: 5`, "The database did not respond in time…"        | Automatic: up to 3 retries with backoff on the server; then the client retries after 5 s. Nothing to clean up |
| Database unreachable        | Fast: no waiting for a connection that will not come; readiness check reports `DOWN` | `503`, `Retry-After: 5`, "The database is unavailable…"                 | Automatic when the database is back (readiness `UP` again); manual if the database stays down             |
| Hotel name / email conflict | Safe: the database constraint keeps one row; the second insert does nothing          | `409`; for registration no token is issued                              | No recovery needed: the first request won; the user chooses another name or logs in                        |
| Unsupported sort value      | Fast: rejected at the API boundary                                                   | `400` with the allowed values                                           | The client corrects the value                                                                              |
| Page offset overflow        | Fast: rejected by validation before any query                                        | `400` with an error for `page`                                          | The client asks for a smaller page                                                                         |

**Why 503 and not 500.** A timeout or a lost connection is temporary and not caused by the
request, so `503 Service Unavailable` with `Retry-After` tells the client that the same request
will probably work later and when to try. `500` stays for faults in our code, where retrying
does not help. The message does not contain query details. Before the client sees `503`, the
repository retries the call up to 3 times with backoff (bonus "Retries with backoff"). This is
safe for writes too: a timed-out statement rolls back its transaction, and inserts use a fixed
id with `ON CONFLICT DO NOTHING`, so a repeated insert cannot create a second row.

## Remaining open issues

- **Total count and page:** read both in one repeatable-read transaction or with a window
  function (`count(*) over ()`), so they come from the same snapshot. Low criticality.
- **Other enum parameters:** `RoomType` and `RoomStatus` still use framework conversion, so an
  unknown value gives `404`; add them to `EnumParamConverterProvider`.
- **Write committed but the answer lost:** if a create commits and the connection breaks before
  the answer, the server retry finds the row and reports a conflict to the same client. Rare;
  an idempotency key for create requests would remove it.

### Reliability tests

| Test                                                                                                                              | What it checks                                                                                           |
|-----------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------|
| [HotelTimeoutTest](../../spectrum-app/src/test/java/edu/ukma/ssdm/teamspectrum/reliability/HotelTimeoutTest.java)                 | Error handling and fault injection: timeout and refused connection give `503`, `Retry-After` and a message; other database errors stay `500` |
| [PaginationBoundaryTest](../../spectrum-app/src/test/java/edu/ukma/ssdm/teamspectrum/reliability/PaginationBoundaryTest.java)     | Boundary values: the largest page that fits (`21474836 × 100`) works, `page=2147483647` gives `400`, `page=-1`, `limit=0` and `limit=101` give `400` |
| [DatabaseRetryTest](../../spectrum-app/src/test/java/edu/ukma/ssdm/teamspectrum/reliability/DatabaseRetryTest.java)               | Fault injection: three attempts on timeouts, no retry on constraint violations                           |

## Bonuses:

### Backoff with jitter:

Added [configurable](../../spectrum-app/src/main/resources/application.properties)
back-off with jitter for
[timeout exceptions](../../spectrum-app/src/main/java/edu/ukma/ssdm/teamspectrum/logic/common/db/DatabaseTimeoutPredicate.java)
thrown by db calls.

```java

@Retry
@ExponentialBackoff
@RetryWhen(exception = DatabaseTimeoutPredicate.class)
public Optional<User> findByEmail(String email) {
    return dsl.selectFrom(USERS)
            .where(USERS.EMAIL.eq(email))
            .queryTimeout(config.queryTimeoutSeconds())
            .fetchOptional(UserRepositoryImpl::toUser);
}

```

### Healthcheck

#### Liveness check

Same for when db `up` or `down`:

```json
{
  "status": "UP",
  "checks": [
    {
      "name": "Database connections health check",
      "status": "UP",
      "data": {
        "<default>": "UP"
      }
    }
  ]
}
```

#### Readiness check

`GET` http://localhost:8080/q/health/ready

##### DB is up

```json
{
  "status": "UP",
  "checks": [
    {
      "name": "Database connections health check",
      "status": "UP",
      "data": {
        "<default>": "UP"
      }
    }
  ]
}
```

##### DB is down:

```json
{
  "status": "DOWN",
  "checks": [
    {
      "name": "Database connections health check",
      "status": "DOWN",
      "data": {
        "<default>": "validation check failed for the default DataSource"
      }
    }
  ]
}
```

### Reliability tests

All tests were tagged with next categories:

- `unit`
- `integration`
- `reliability`

To be able to run them separately.

e.g. for `reliability` tests:
```shell
./mvnw -B test -Dgroups=reliability
```


See [ci workflow](../../.github/workflows/ci.yml)
`Run reliability tests` step for reliability tests run.

See [successful run](https://github.com/ukma-fin-ssdm-2026/Spectrum-project/actions/runs/42400630906/job/128487398504?pr=104)

#### AI usage:

Initial draft was made with LLM.