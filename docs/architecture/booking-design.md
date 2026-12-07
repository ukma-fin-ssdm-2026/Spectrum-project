# Booking backend

This increment implements booking lifecycle and date-based availability in the existing
Quarkus application. Payments, notifications, a calendar API, ratings, automatic completion,
room deletion and scoped worker permission grants remain deferred.

## Hotel policy and lifecycle

Each hotel stores `pendingBookingExpiration` (initially `PT24H`), `checkInTime` (initially
`15:00`) and `timeZone` (initially `Europe/Kyiv`). Only ADMIN may read or replace policy
through `/v1/api/hotels/{hotelId}/booking-settings`. Existing hotel creation permissions
remain unchanged; new hotels receive defaults and workers cannot customize the policy.

Bookings reference physical rooms. PENDING and APPROVED reserve half-open date ranges
`[checkIn, checkOut)`; checkout/check-in adjacency is allowed. Workers approve pending
bookings or cancel pending/approved bookings. Worker rejection is cancellation of a pending
booking. Clients may cancel their own bookings before their snapshotted check-in instant.
Cancellation is terminal: a new booking is required to reserve the room again.

At creation, resolve check-in using the hotel's time and zone. If creation precedes
`checkInInstant - pendingBookingExpiration`, persist that cutoff as the expiration instant.
Bookings created at or after the cutoff have no automatic expiration. Creation at or after
check-in is rejected. Existing bookings keep their deadline and price snapshots when hotel
settings change. Configuration accepts a positive ISO duration and an IANA time zone.

All timestamps and deadline comparisons in this feature come from an injected application
`Clock`, replaceable in tests. SQL receives time parameters rather than generating time.
Expired pending bookings are effectively CANCELLED immediately, including in list filters,
counts, availability and room guards, even before cleanup persists the cancellation.

## Transaction protocol

Inventory mutations use ordinary PostgreSQL REPEATABLE READ transactions and row locks.
There is no exclusion constraint or PostgreSQL extension requirement. The lock order is
hotel (FOR SHARE), room (FOR UPDATE), then booking. Each inventory writer increments the
room's `booking_revision` in the same transaction before checking availability or guards.
The revision write makes stale repeatable-read snapshots fail serialization instead of
missing a previously committed booking after waiting for a room lock. Every application
inventory write must follow this protocol; arbitrary SQL writes can bypass the invariant.

Each retry starts a fresh transaction, rereads policy and samples the application clock
after acquiring locks. Serialization failures and deadlocks retry the whole transaction
with bounded backoff and lock waits. Exhausted transient failures return 503, while a
confirmed overlapping booking or invalid transition returns 409. No external I/O belongs
inside the locked transaction. Different rooms can be booked independently.

`RetryingTransactions` delegates a complete attempt to a separate CDI bean annotated with
`@Retry`, `@ExponentialBackoff` and an inventory-specific retry predicate. It retries
serialization failures, deadlocks, lock failures and database timeouts; unrelated repository
retry policies remain unchanged. Exhaustion is translated to a sealed unavailable result
after the retry interceptor completes. There are no application retry loops or sleeps.

One invocation deadline caps database timeouts by the remaining retry budget. No new database
attempt starts after the deadline. SmallRye's exponential backoff can finish up to one
configured delay plus jitter after the budget; this is not a strict HTTP response deadline.
Booking contention and scheduler settings are injected through `AppConfig.BookingConfig`.

## Code boundaries

`BookingServiceImpl` starts each booking use case through `RetryingTransactions` and passes
the transaction's `DSLContext` to concrete repository methods. The service owns creation,
lifecycle and visibility decisions, effective expiration, clock sampling and bounded cleanup.
`BookingRepositoryImpl` owns booking SQL and generated-record mapping; hotel and room
repositories own their lock queries. Locked policy and room snapshots are immutable domain
records. Room locking advances `booking_revision` before the service samples the clock.
The scheduler calls the booking service for expiration, without issuing SQL. Room mutation
and hotel settings persistence reuse the SQL-free retry boundary. No inventory SQL or
cross-repository workflow remains in a shared transaction helper.

Dedicated API factories parse booking commands, cancellation, actor identity, pagination and
hotel settings into typed inputs. Parse failures carry field errors; constructors do not
validate booking/settings records. Malformed transport JSON remains a framework concern.
Reads and mutations use feature-specific sealed outcomes for expected business failures,
including forbidden access and temporary unavailability, instead of booking exceptions.

## Stateless expiration and availability

The scheduler performs startup cleanup and periodic bounded scans (default: 60 seconds).
The database holds all deadlines and work state. No in-memory timer, cursor, work queue or
instance ownership is needed. Candidate discovery does not lock bookings before rooms;
cleanup uses the common lock protocol, skips locked rooms, and rechecks expiration after
locking. Concurrent instances and restarts are safe. Creation lazily releases expired
holds, and approval rejects expired requests regardless of scheduler progress.

Dated hotel search requires one ACTIVE, available room satisfying price and amenity filters.
Room search uses the same overlap rule and returns available counts by type before
pagination. Pending/approved current or future stays prevent room edits and deactivation.

## Authorization and validation

At `/v1/api/bookings`, POST creates a booking and GET lists bookings.
At `/v1/api/bookings/{bookingId}`, GET reads the booking, PUT approves it, and DELETE cancels it.
The API uses the JWT subject UUID as the client identity when checking ownership.

Booking writes require `Content-Type: application/json`, including approval and cancellation
with no body. Cancellation accepts an optional typed JSON body with `reason`; an empty request
means no reason. Unsupported or missing content types on these operations return 415.

Clients see only their own bookings; another client's detail request returns 403.
Temporarily, every WORKER may view/manage bookings across all hotels. ADMIN does not gain
worker operations implicitly. This is an explicit exception to SEC-001 hotel scoping and
SEC-003 PermissionGrant enforcement, not completion of those requirements.

Large end-to-end tests use the JUnit `acceptance` tag and are run separately from ordinary
integration tests. Small PostgreSQL transaction/race tests remain in the normal suite.
The 100-request/one-success benchmark is deferred; no throughput or latency compliance is
claimed from smaller correctness tests.
