INSERT INTO amenities (name)
VALUES
    ('air-conditioning'),
    ('balcony'),
    ('bathtub'),
    ('blackout-curtains'),
    ('coffee-maker'),
    ('desk'),
    ('hairdryer'),
    ('heating'),
    ('iron'),
    ('kitchenette'),
    ('microwave'),
    ('minibar'),
    ('parking'),
    ('pool'),
    ('refrigerator'),
    ('safe'),
    ('sauna'),
    ('television'),
    ('wheelchair-accessible'),
    ('wifi')
ON CONFLICT (name) DO NOTHING;
