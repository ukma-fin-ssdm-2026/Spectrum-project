# API design

Go back to the [Main README](../../README.md).

## 1. Overview

- Local base URL: `http://localhost:8080`
- API style: REST, JSON over HTTP
- Framework: Quarkus (Java 21); resource code is in
  [`spectrum-app/src/main/java/edu/ukma/ssdm/teamspectrum/api`](../../spectrum-app/src/main/java/edu/ukma/ssdm/teamspectrum/api)
- Specification: [`openapi.yaml`](openapi.yaml), generated from the code (Code-First)
- Interactive documentation: Swagger UI at `http://localhost:8080/api-docs` locally and on
  [GitHub Pages](https://ukma-fin-ssdm-2026.github.io/Spectrum-project/)
- Storage: PostgreSQL, configured through `DB_URL`, `DB_USERNAME`, and `DB_PASSWORD`; Flyway
  applies the migrations at startup
- Authentication: JWTs are issued by the auth endpoints and returned in an `access_token` cookie.
  Hotel creation requires `WORKER` or `ADMIN`; room creation and updates require `WORKER`.
- Resource paths: hotel and room resources use `/v1/api`; registration and login use `/v1/auth`

## 2. Resource model

Resources follow the [data model](../architecture/data-model.md). The API currently exposes these
fields:

### Hotel

- `hotelId` (UUID), `name` (3–40 non-blank characters), and `address`
- `address` contains `city`, `district`, and `street` (each 3–30 non-blank characters), plus
  `buildingNumber` (integer from 1 to 100)
- Response-only fields: `pictureUrl`, `rating` (0–5), and `amenities`
- Hotel amenities are aggregated from the amenities on its rooms. Hotel creation accepts only
  `name` and `address`. Hotel responses expose `pricePerNight` as the lowest nightly rate
  among active rooms and `priceCurrency` as `USD`. When there are no active rooms or
  any active room lacks a conversion rate, `pricePerNight` is `null`. Display it as
  “Price unavailable.” Hotel price filters and sorting use USD. The service caches
  successful exchange-rate quotes for one hour.

### Room

- Nested under a hotel: `/v1/api/hotels/{hotelId}/rooms`
- `roomId` and `hotelId` (UUIDs), `roomNumber` (3–40 non-blank characters), `roomType`
  (`SINGLE`, `DOUBLE`, or `SUITE`), `pricePerNight`, `roomStatus` (`ACTIVE` or `INACTIVE`), and
  `amenities`
- `pricePerNight` is an object containing a positive `amount` (at most 1,000,000,000) and a
  supported three-character ISO 4217 `currency` code
- On room updates, `pricePerNight` can supply a new amount and currency.
- Room numbers are unique within a hotel. Room creation and updates can include up to 20 unique
  amenities, each 2–40 characters long.

## 3. Endpoints

| Method | Path | Purpose | Success | Other documented statuses |
|--------|------|---------|---------|----------------------------|
| POST | `/v1/auth/register` | Register a client account | 201 | 400, 409 |
| POST | `/v1/auth/login` | Log in and issue an access token | 200 | 400, 401 |
| POST | `/v1/auth/register/worker` | Complete worker registration with a one-time invitation token | 201 | 400, 409, 410 |
| POST | `/v1/api/admin/worker-invitations` | Create a one-time worker registration link (ADMIN) | 201 | 400, 401, 403, 409 |
| POST | `/v1/api/hotels` | Create a hotel (WORKER or ADMIN) | 201 | 400, 401, 403, 409 |
| GET | `/v1/api/hotels` | Search and list hotels | 200 | 400 |
| GET | `/v1/api/hotels/{hotelId}` | Get one hotel | 200 | 400, 404 |
| POST | `/v1/api/hotels/{hotelId}/rooms` | Create a room (WORKER) | 201 | 400, 401, 403, 404, 409 |
| GET | `/v1/api/hotels/{hotelId}/rooms` | Search and list rooms for a hotel | 200 | 400 |
| GET | `/v1/api/hotels/{hotelId}/rooms/{roomId}` | Get one room | 200 | 400, 404 |
| PUT | `/v1/api/hotels/{hotelId}/rooms/{roomId}` | Update supplied room fields (WORKER) | 200 | 400, 401, 403, 404, 409 |
| POST | `/v1/api/bookings` | Request a booking (CLIENT) | 201 | 400, 401, 403, 404, 409, 415, 503 |
| GET | `/v1/api/bookings` | List own bookings, or all bookings for WORKER | 200 | 400, 401, 403, 503 |
| GET | `/v1/api/bookings/{bookingId}` | Get one of the client's own bookings, or any booking for WORKER | 200 | 401, 403, 404, 503 |
| PUT | `/v1/api/bookings/{bookingId}` | Approve a pending booking (WORKER) | 200 | 401, 403, 404, 409, 415, 503 |
| DELETE | `/v1/api/bookings/{bookingId}` | Cancel one of the client's own bookings before check-in, or any booking for WORKER | 200 | 400, 401, 403, 404, 409, 415, 503 |
| GET / PUT | `/v1/api/hotels/{hotelId}/booking-settings` | Read or replace hotel policy (ADMIN) | 200 | 400, 401, 403, 404, 503 |

`404` responses from resource lookups and mutation failures currently have empty bodies. A room
list request for a hotel with no matching rooms returns an empty page.

## 4. Request and response behavior

### Authentication

Registration accepts `email` (valid email, at most 254 characters) and `password` (12–72
characters). New accounts receive the `CLIENT` role. Login accepts a valid email and non-blank
password. Successful registration and login return `expiresIn` in the JSON body and set an
`access_token` cookie with `HttpOnly`, `Secure`, and `SameSite=Lax` attributes, scoped to `/v1/api`.
The cookie carries the JWT used to authorize protected hotel and room writes.

Workers are not registered by themselves: an administrator creates an invitation
(`POST /v1/api/admin/worker-invitations` with the worker's email) and sends the returned
`registrationUrl` (`WORKER_REGISTRATION_URL?token=...`, valid until `expiresAt`). The worker
completes the registration with the token and a password (`POST /v1/auth/register/worker`); an
expired or used token gives `410 Gone`. The first administrator is created at startup from
`BOOTSTRAP_ADMIN_EMAIL` and `BOOTSTRAP_ADMIN_PASSWORD` when `BOOTSTRAP_ADMIN_ENABLED=true`.

### Hotel and room search

Both list endpoints accept `page` (default `0`, minimum `0`) and `limit` (default `10`, range
`1`–`100`). Responses contain `items`, `totalItems`, `totalPages`, `currentPage`, and `limit`.

Hotel search accepts `location` (2–100 characters; matches city or district, case-insensitively),
`minPrice`, `maxPrice`, `minRating`, `maxRating`, repeated `amenity` parameters (up to 20, each
2–40 characters), `sortBy` (`RATING` or `PRICE_PER_NIGHT`, default `RATING`), and `sortOrder`
(`ASC` or `DESC`, default `DESC`). Price values must be non-negative and ratings must be from 0
to 5.

Room search accepts `roomType`, `roomStatus`, `minPrice`, `maxPrice`, repeated `amenity`
parameters, `sortBy` (`ROOM_NUMBER` or `PRICE_PER_NIGHT`, default `PRICE_PER_NIGHT`), and
`sortOrder` (`ASC` or `DESC`, default `ASC`). Price values must be non-negative. Both search
endpoints also accept paired `checkIn` and `checkOut` dates that must be today or later, with
checkout after check-in. Dated searches filter by effective room availability. A hotel must
have one active, available room satisfying its room filters; room pages include available
counts by room type before pagination.

The room update body is a partial update: omitted or `null` fields are left unchanged. Supplying
`amenities` replaces the room's amenity set; omitting it preserves the current set. An empty object
is accepted and leaves the room unchanged.

### Booking lifecycle

Creation requires `hotelId`, `roomId`, `checkIn`, and `checkOut`. The room must belong to the
specified hotel or creation returns 404. A new booking starts as `PENDING` and holds the room
for the requested dates.

Workers use `PUT` with an empty body to approve an unexpired `PENDING` booking. The response
returns the `APPROVED` booking. Repeating approval returns the existing approved booking.
Attempting to approve a cancelled or expired booking returns 409.

Clients use `DELETE` to cancel their own `PENDING` or `APPROVED` bookings before the scheduled
check-in time. Workers can cancel those bookings at any time. The request accepts an optional
JSON object with a `reason` of up to 1000 characters. Cancellation releases the room and returns
the retained booking record with status `CANCELLED`. Repeating cancellation returns the existing
cancelled booking. A client's attempt to cancel an active booking at or after check-in returns 409.

All booking writes require `Content-Type: application/json`, including empty approval and
cancellation requests. Missing or unsupported media types return 415.

### Status codes and validation

Hotel policy accepts `pendingBookingExpiration` (positive ISO duration in whole seconds),
`checkInTime` (local time in whole seconds) and `timeZone` (IANA zone). Policy is persisted
per hotel by ADMIN.

Booking/settings factories return field errors for invalid inputs; expected domain failures
are mapped from sealed service outcomes. Inventory conflicts return 409 and exhausted
transient database failures return 503.

- `POST` creation returns `201 Created` with the created resource; room update returns `200 OK`
  with the updated room. Reads return `200 OK`.
- `400 Bad Request` is used for request validation failures, including invalid path UUIDs and
  query parameters.
- `401 Unauthorized` indicates a missing or invalid authentication token on protected writes;
  `403 Forbidden` indicates the authenticated role lacks permission.
- `404 Not Found` indicates a missing hotel or room on lookups and room mutations.
- `409 Conflict` indicates a duplicate hotel name or a duplicate room number within its hotel.

Validation failures use a JSON object with a `fields` array. Each item contains `path` and
`message`, for example:

```json
{
  "fields": [
    { "path": "name", "message": "size must be between 3 and 40" }
  ]
}
```

Validation errors have this body shape; other error responses such as conflicts, unauthorized,
forbidden, and not found are currently empty. Error responses do not include a machine-readable
error code or request ID.

## 5. Design decisions and current gaps

### Code-first specification

The OpenAPI document is generated from the Quarkus resource and model annotations, keeping request
and response schemas close to the implementation. The application writes the generated schema to
`docs/api` during its configured build/startup workflow.

### Pagination

Lists use page-based offset pagination with defaults `page=0` and `limit=10`, and a maximum limit
of 100. The page is limited so that `page × limit` fits into an `int` (PR #112). The response wraps items with `totalItems`, `totalPages`, `currentPage`, and `limit`.

### Booking behavior

See the [booking design](../architecture/booking-design.md) for expiration, authorization,
snapshot and transaction rules, including the temporary global worker access exception.

### Versioning

Hotel and room routes are under `/v1/api`, while auth routes are under `/v1/auth`. A breaking
change should use a new major path version and keep the previous version available during a
migration. Backward-compatible additions do not require a version change.

### AI usage note

This document was drafted with LLM from the API source code and the generated
specification. Verification: reviewed in the pull request before merging.
