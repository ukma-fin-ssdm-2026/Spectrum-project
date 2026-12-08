# Requirements Traceability Matrix (RTM)

Go back to the [Main README](../../README.md).

Links each user story to its functional requirements, non-functional requirements and the
test cases that will verify it. Sources: [User stories](user-stories.md),
[Requirements](requirements.md).

| Story  | Type | Description                             | Related FR             | Related NFR      | Test cases                                                                                                          |
|--------|------|-----------------------------------------|------------------------|------------------|---------------------------------------------------------------------------------------------------------------------|
| US-001 | FR   | Client sees available hotels for dates  | FR-008                 | PERF-001         | Test-01: search returns only hotels with free rooms; Test-02: search ≤ 2 s, 20 users; TP-10, TP-15, TP-19; `RoomAvailabilityAcceptanceTest` (dated search, half-open ranges) |
| US-002 | FR   | Client filters the hotel list           | FR-009, FR-010, FR-011 | PERF-001         | Test-03: combined filters use AND logic; Test-02: filtered search ≤ 2 s; TP-11, TP-15                               |
| US-003 | FR   | Client opens a hotel's page             | FR-012, FR-025         | —                | Test-04: hotel page shows name, photos, price, rating, address(map), policies, available amenities, and description; TP-17 |
| US-004 | FR   | Client sorts the hotels' search results | FR-023, FR-024         | —                | Test-05: hotels are sorted, order applies even while filtering result; TP-16                                        |
| US-005 | FR   | Client sees available rooms in a hotel  | FR-012                 | USB-001          | Test-06: room list shows only rooms free for the selected dates; TP-12, TP-20, TP-21; `RoomAvailabilityAcceptanceTest` (free rooms and counts by type) |
| US-006 | FR   | Worker creates a room                   | FR-001                 | SEC-003          | Test-07: invalid fields rejected; Test-08: worker without grant gets `403`; TP-5, TP-6, TP-7, TP-8, TP-9            |
| US-007 | FR   | Worker views the hotel's rooms          | FR-017                 | —                | Test-09: search and filters return matching rooms only                                                              |
| US-008 | FR   | Worker views and manages room details   | FR-005, FR-006, FR-007 | SEC-003          | Test-10: deactivated room hidden from clients; Test-08: `403` without grant                                         |
| US-009 | FR   | Worker edits a room                     | FR-002, FR-003         | SEC-003          | Test-11: occupied room cannot be edited; Test-08: `403` without grant                                               |
| US-010 | FR   | Worker deletes a room                   | FR-004                 | SEC-003          | Test-12: booked or occupied room cannot be deleted; Test-08: `403` without grant                                    |
| US-011 | FR   | Client books a room                     | FR-013, FR-015         | REL-001, USB-001 | Test-13: 100 concurrent bookings of same room and dates → 1 booking; Test-14: email sent; TP-21; `BookingAcceptanceTest`, `BookingControllerTest`, `BookingPolicyTest`, `BookingContentionTest` (lock and retry budget) |
| US-012 | FR   | Client is notified about a cancellation | FR-007, FR-016         | SEC-001          | Test-15: cancellation email sent; Test-16: client sees only own bookings; Test-16 covered by `BookingControllerTest` (`otherClientsBookingReturnsForbidden`) |
| US-013 | FR   | Visitor registers an account            | FR-019, FR-020         | SEC-002          | TP-1, TP-2, TP-13, TP-14                                                                                            |
| US-014 | FR   | Registered user logs in                 | FR-021, FR-022         | SEC-002          | TP-3, TP-4, TP-14                                                                                                   |
| —      | NFR  | Pull request quality gates              | —                      | MAINT-001        | Test-18: required CI workflows pass and static analysis reports no new critical or high-severity findings           |

## Gaps

- Stories without an NFR: US-003, US-004, US-007.
- MAINT-001 is cross-cutting and can't be related to any single user story; it is traced
  in the NFR row.
- SEC-002 (password hashing) is related to US-013 and US-014; it is covered by TP-14
  (the stored hash is not the password and verifies with bcrypt).
- USB-001 is related to US-005 and US-011; planned test: TP-21, at least 4 of 5 first-time
  users complete room search and booking without assistance within 5 minutes.
- FRs without a story: FR-014 (rate a hotel), FR-018 (manage workers' permissions), FR-026
  (booking approval/rejection), FR-027 (booking approval/rejection notification). FR-026 is
  implemented (PR #115) and tested by `BookingAcceptanceTest` and
  `UserBookingFlowAcceptanceTest` (a worker approves a client's booking); a story is still to be
  written.
- Not covered yet: Test-13 (100 concurrent bookings of the same room) is planned; the current
  `BookingContentionTest` checks that a lock timeout is temporary and releases all state.
  Notifications (FR-015, FR-016, FR-027) are not implemented, so Test-14 and Test-15 are planned.
- Implemented endpoint without a story or FR: `POST /v1/api/hotels` (create a hotel). It is
  covered by TP-18 against SEC-003 (only authorized staff may change hotel data); a story and
  an FR for hotel management are still to be written.

### AI usage note:

The matrix and test case names were drafted with an LLM (Claude) from the user stories and
requirements. Verification: reviewed by the team in the pull request before merging.
Maintainability and Usability related changes were drafted with LLM.
