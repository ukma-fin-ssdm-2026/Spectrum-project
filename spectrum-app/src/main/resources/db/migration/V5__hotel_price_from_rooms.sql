-- The price per night of a hotel is its "price from": the lowest price of its active rooms in UAH
-- (the hotel search filters and sorts by it). Rooms in other currencies are not compared, and a
-- hotel without an active room in UAH has price 0. The database keeps the value up to date.

CREATE FUNCTION refresh_hotel_price(target_hotel UUID) RETURNS VOID AS $$
    UPDATE hotels
    SET price_per_night = COALESCE(
        (SELECT MIN(r.price_per_night)
         FROM rooms r
         WHERE r.hotel_id = target_hotel
           AND r.room_status = 'ACTIVE'
           AND r.currency = 'UAH'),
        0)
    WHERE id = target_hotel;
$$ LANGUAGE sql;

CREATE FUNCTION rooms_refresh_hotel_price() RETURNS TRIGGER AS $$
BEGIN
    IF TG_OP IN ('UPDATE', 'DELETE') THEN
        PERFORM refresh_hotel_price(OLD.hotel_id);
    END IF;
    IF TG_OP IN ('INSERT', 'UPDATE') THEN
        PERFORM refresh_hotel_price(NEW.hotel_id);
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER rooms_refresh_hotel_price
AFTER INSERT OR UPDATE OF price_per_night, currency, room_status, hotel_id OR DELETE ON rooms
FOR EACH ROW EXECUTE FUNCTION rooms_refresh_hotel_price();

-- Existing hotels
UPDATE hotels h
SET price_per_night = COALESCE(
    (SELECT MIN(r.price_per_night)
     FROM rooms r
     WHERE r.hotel_id = h.id AND r.room_status = 'ACTIVE' AND r.currency = 'UAH'),
    0);
