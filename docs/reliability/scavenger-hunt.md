## Scavenger hunt

Go back to the [Main README](../../README.md).

Seven different risks found in the code (the same pattern in several classes is one finding).
Their status, the fixes and the failure modes are in the
[reliability report](reliability-report.md).

### Repositories: `UserRepositoryImpl`, `HotelRepositoryImpl`, `RoomRepositoryImpl`

#### No timeout on database queries

__Category:__ `E` \
__Code:__ (the same pattern in all three repositories)

```java
  public Optional<User> findByEmail(String email) {
    return dsl.selectFrom(USERS)
            .where(USERS.EMAIL.eq(email))
            .fetchOptional(UserRepositoryImpl::toUser);
}
```

__Why is it dangerous:__ a slow or locked query blocks the request thread with no limit. \
__Potential impact:__ thread starvation and degraded availability: one stuck query can take
down unrelated requests.

| Field        | Explanation                                                                                                                                                                                                                                                                                                                                                                                                   |
|--------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **Fault**    | Queries without a timeout in [UserRepositoryImpl](../../spectrum-app/src/main/java/edu/ukma/ssdm/teamspectrum/logic/auth/UserRepositoryImpl.java), [HotelRepositoryImpl](../../spectrum-app/src/main/java/edu/ukma/ssdm/teamspectrum/logic/hotel/HotelRepositoryImpl.java) and [RoomRepositoryImpl](../../spectrum-app/src/main/java/edu/ukma/ssdm/teamspectrum/logic/room/RoomRepositoryImpl.java) |
| **Error**    | A query blocks for as long as the database holds it                                                                                                                                                                                                                                                                                                                                                           |
| **Failure**  | The request hangs, and when the connection pool is exhausted other requests fail with `500`                                                                                                                                                                                                                                                                                                                   |
| **Severity** | High                                                                                                                                                                                                                                                                                                                                                                                                          |

### HotelRepositoryImpl

#### `add` method doesn't handle name conflict

__Category:__ `A` \
__Code:__

```java
  public void add(HotelRecord hotel) {
    dsl.transaction(
            configuration -> {
                DSLContext tx = DSL.using(configuration);
                tx.insertInto(HOTELS)
                        .set(HOTELS.ID, hotel.id())
                        .set(HOTELS.NAME, hotel.name())
                        .set(HOTELS.CITY, hotel.address().city())
                        .set(HOTELS.DISTRICT, hotel.address().district())
                        .set(HOTELS.STREET, hotel.address().street())
                        .set(HOTELS.BUILDING_NUMBER, hotel.address().buildingNumber())
                        .set(HOTELS.PICTURE_URL, hotel.pictureUrl())
                        .set(HOTELS.PRICE_PER_NIGHT, hotel.pricePerNight())
                        .set(HOTELS.RATING, hotel.rating())
                        .execute();
            });
}

```

__Why is it dangerous:__ The service checks for a duplicate before calling
`HotelRepositoryImpl.add`, but another request can insert the same name between those
operations. The insert has no conflict handling, and the resulting uniqueness exception is
not translated into `NameConflict`. \
__Potential impact:__ Concurrent hotel creation can return HTTP `500` instead of the
documented HTTP 409 conflict response.

| Field        | Explanation                                                                                                             |
|--------------|-------------------------------------------------------------------------------------------------------------------------|
| **Fault**    | [HotelRepositoryImpl](../../spectrum-app/src/main/java/edu/ukma/ssdm/teamspectrum/logic/hotel/HotelRepositoryImpl.java) |
| **Error**    | Confict error is raised due to existence of hotel with such name                                                        |
| **Failure**  | `500` error code                                                                                                        |
| **Severity** | Medium                                                                                                                  |

### GetRoomsParams

#### No validation for enums in `GetRoomsParams`

__Category:__ `C`, `A` \
__Code:__

```java
public record GetRoomsParams(
        @QueryParam("roomType")
        @Parameter(
                name = "roomType",
                in = ParameterIn.QUERY,
                example = RoomType.Values.Double,
                schema =
                @Schema(
                        enumeration = {
                                RoomType.Values.Single,
                                RoomType.Values.Double,
                                RoomType.Values.Suite
                        }))
        RoomType roomType) {
}
```

__Why is it dangerous:__ Invalid values for enums are not handled and cause
`IllegalArgumentException` \
__Potential impact:__ Wrong handling of invalid value which will confuse user

| Field        | Explanation                                                                                                |
|--------------|------------------------------------------------------------------------------------------------------------|
| **Fault**    | [GetRoomsParams](../../spectrum-app/src/main/java/edu/ukma/ssdm/teamspectrum/api/room/GetRoomsParams.java) |
| **Error**    | Enum types are not checked                                                                                 |
| **Failure**  | `404` instead of a validation error (`400`)                                                |
| **Severity** | Medium                                                                                                     |

### AuthServiceImpl

#### `userRepository.add(user)` result is ignored

__Category:__ `D` \
__Code:__

```java
  public IssuedToken register(RegisterRequest request) {
    logger.debug("Register request: {}", request.email());
    String email = userFactory.normalizeEmail(request.email());
    User user = userFactory.create(email, request.password());
    if (userRepository.findByEmail(user.email()).isPresent()) {
        throw new EmailAlreadyRegisteredException();
    } else {
        userRepository.add(user);
        logger.debug("Registered user: {}", user.email());
        return tokenFactory.create(user);
    }
}
```

__Why is it dangerous:__ `add` returns `false` when an email conflict prevents insertion,
but this result is ignored. Concurrent registrations can both pass the initial lookup, and
the losing request still logs success and receives a token. \
__Potential impact:__ HTTP 201 and a signed token can be returned for a user ID that was
never persisted, causing inconsistent authentication and later failures when that ID is
used.

| Field        | Explanation                                                                                                    |
|--------------|----------------------------------------------------------------------------------------------------------------|
| **Fault**    | [AuthServiceImpl](../../spectrum-app/src/main/java/edu/ukma/ssdm/teamspectrum/logic/auth/AuthServiceImpl.java) |
| **Error**    | Token is granted even when `add` returns false                                                                 |
| **Failure**  | User without account receives working token                                                                    |
| **Severity** | High                                                                                                           |

### HotelServiceImpl and RoomServiceImpl

#### Offset calculation for a page may overflow int

__Category:__ `C`, `A` \
__Code:__ (the same in `HotelServiceImpl.search` and `RoomServiceImpl.findPage`)

```java
  public HotelSearchPage search(HotelSearchCriteria criteria) {
    int offset = Math.multiplyExact(criteria.page(), criteria.limit());
    return new HotelSearchPage(
            repository.search(criteria, offset, criteria.limit()), repository.count(criteria));
}
```

__Why is it dangerous:__ pagination validation permits any non-negative `int` page and limits
up to 100. `page=2147483647&limit=100` passes those constraints, but `Math.multiplyExact`
throws an unhandled `ArithmeticException`. \
__Potential impact:__ client-controlled input produces `500` instead of a validation error.

| Field        | Explanation                                                                                                                                                                                                           |
|--------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **Fault**    | [HotelServiceImpl](../../spectrum-app/src/main/java/edu/ukma/ssdm/teamspectrum/logic/hotel/HotelServiceImpl.java) and [RoomServiceImpl](../../spectrum-app/src/main/java/edu/ukma/ssdm/teamspectrum/logic/room/RoomServiceImpl.java) multiply page and limit without an upper bound on the page |
| **Error**    | `ArithmeticException` (int overflow)                                                                                                                                                                                  |
| **Failure**  | `500` for a request that should get `400`                                                                                                                                                                             |
| **Severity** | Medium                                                                                                                                                                                                                |

### DatabaseErrorMapper (no mapper before the fix)

#### An unreachable database is reported as an internal error

__Category:__ `E` \
__Code:__ before the fix there was no mapper for `org.jooq.exception.DataAccessException`, so
every database exception, including a refused connection (SQLState `08001`) and a timeout
after the retries, reached the client as the framework's default:

```text
HTTP/1.1 500 Internal Server Error
```

__Why is it dangerous:__ the client cannot tell a temporary outage from a bug, so it does not
know that retrying later helps, and monitoring counts an outage as server errors. \
__Potential impact:__ users see a generic error during every database restart or network
failure.

| Field        | Explanation                                                                                       |
|--------------|---------------------------------------------------------------------------------------------------|
| **Fault**    | No mapping for database exceptions that are temporary (lost connection, timeout)                  |
| **Error**    | `DataAccessException` with a connection or timeout cause reaches the REST layer                  |
| **Failure**  | `500` without a message for a temporary outage, instead of `503` with `Retry-After`              |
| **Severity** | High                                                                                              |

### HotelServiceImpl

#### Total count and page are read in separate statements

__Category:__ `D` \
__Code:__

```java
    return new HotelSearchPage(
            repository.search(criteria, offset, criteria.limit()), repository.count(criteria));
```

__Why is it dangerous:__ the page and the total are two queries without a common snapshot. A
hotel created or deleted between them makes the total disagree with the items. \
__Potential impact:__ the client may show a wrong number of pages or an empty last page.

| Field        | Explanation                                                                                          |
|--------------|------------------------------------------------------------------------------------------------------|
| **Fault**    | Two independent reads in `HotelServiceImpl.search`                                                   |
| **Error**    | `totalItems` and `items` come from different states of the database                                  |
| **Failure**  | Wrong page count or an empty last page under concurrent changes                                      |
| **Severity** | Low                                                                                                  |

#### AI usage:

LLM was used to draft troubleshooting measures