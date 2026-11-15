ALTER TABLE hotels
    ADD COLUMN pending_booking_expiration_seconds BIGINT NOT NULL DEFAULT 86400 CHECK (pending_booking_expiration_seconds > 0),
    ADD COLUMN check_in_time TIME NOT NULL DEFAULT '15:00:00',
    ADD COLUMN time_zone VARCHAR NOT NULL DEFAULT 'Europe/Kyiv';

ALTER TABLE rooms ADD COLUMN booking_revision BIGINT NOT NULL DEFAULT 0;

CREATE TYPE booking_status AS ENUM ('PENDING', 'APPROVED', 'CANCELLED');

CREATE TABLE bookings (
    id UUID PRIMARY KEY,
    hotel_id UUID NOT NULL REFERENCES hotels(id),
    room_id UUID NOT NULL,
    client_id UUID NOT NULL REFERENCES users(id),
    check_in DATE NOT NULL,
    check_out DATE NOT NULL,
    status booking_status NOT NULL,
    check_in_at TIMESTAMPTZ NOT NULL,
    check_out_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL,
    approved_at TIMESTAMPTZ,
    cancelled_at TIMESTAMPTZ,
    cancellation_reason TEXT,
    price_per_night DECIMAL NOT NULL CHECK (price_per_night >= 0),
    currency VARCHAR(3) NOT NULL,
    total_price DECIMAL NOT NULL CHECK (total_price >= 0),
    FOREIGN KEY (room_id, hotel_id) REFERENCES rooms(id, hotel_id),
    CHECK (check_out > check_in),
    CHECK (check_out_at > check_in_at)
);

CREATE INDEX bookings_room_dates_idx ON bookings(room_id, check_in, check_out) WHERE status IN ('PENDING', 'APPROVED');
CREATE INDEX bookings_pending_expiration_idx ON bookings(expires_at, room_id) WHERE status = 'PENDING' AND expires_at IS NOT NULL;
CREATE INDEX bookings_client_created_idx ON bookings(client_id, created_at DESC, id);
