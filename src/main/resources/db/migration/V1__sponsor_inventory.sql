--Preserve every original spreadsheet field. Existing demo installations already have this table
CREATE TABLE IF NOT EXISTS inventory (
    item_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, item_name varchar(150) NOT NULL,
    quantity integer NOT NULL CHECK (quantity>=0), size varchar(50), gender varchar(50),
    color varchar(50), brand varchar(100), date_received date, donor varchar(150), 
    acknowledged varchar(30), status varchar(50), estimated_value numeric(12,2), school varchar(150), notex text
);

CREATE TABLE donor_record(
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, kind text NOT NULL CHECK (kind IN('Individual', 'Organization')),
    first_name varchar(100), last_name varchar(100), organization varchar(200), display_name text GENERATED ALWAYS AS 
        (CASE WHEN kind = 'Individual' THEN first_name || ' ' || last_name ELSE organization END) STORED,
        CHECK((kind = 'Individual' AND first_name IS NOT NULL AND last_name IS NOT NULL AND organization IS NULL)
        OR (kind = 'Organization' AND organization IS NOT NULL AND first_name IS NULL AND last_name IS NULL))
);

CREATE TABLE partner_school(
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, name varchar(15) NOT NULL
);

CREATE UNIQUE INDEX school_name_unique ON partner_school(lower(name));
INSERT INTO partner_school(name) VALUES('John Rolfe'), ('Brookland'),('Falling Creek'),('Salem Church'),('Lucille Brown');

CREATE TABLE catalog_item(
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, category text NOT NULL CHECK(category IN ('Sports', 'Music', 'Arts', 'Clubs')),
    name varchar(150) NOT NULL, size_group text NOT NULL CHECK(size_group IN('Numeric', 'Clothing', 'General')),
    suggested_unit_value numeric(12,2) CHECK (suggested_unit_value >= 0)
);

CREATE UNIQUE INDEX catalog_name_unique ON catalog_item (category,lower(name));
INSERT INTO catalog_item(category,name,size_group) VALUES
 ('Sports','Basketball','Numeric'),('Sports','Cleats','Numeric'),('Sports','Running shoes','Numeric'),
 ('Sports','Baseball pants','General'),('Sports','Athletic shirt','Clothing'),
 ('Music','Instrument','General'),('Arts','Art supplies','General'),('Clubs','Club supplies','General');

-- One donation is one drop-off. Each kind of item in that drop-off gets its own donation_line row.
CREATE TABLE donation (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    donor_id bigint NOT NULL REFERENCES donor_record, received date NOT NULL
);
CREATE TABLE donation_line (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    donation_id bigint NOT NULL REFERENCES donation, catalog_id bigint NOT NULL REFERENCES catalog_item,
    received_qty integer NOT NULL CHECK (received_qty > 0),
    remaining integer NOT NULL CHECK (remaining BETWEEN 0 AND received_qty),
    size varchar(50), gender varchar(50), color varchar(50), brand varchar(100), condition_note varchar(100),
    recorded_value numeric(12,2) CHECK (recorded_value >= 0),
    value_basis text CHECK (value_basis IN ('Unit','Whole line')),
    notes text, recorded_by text NOT NULL, submission uuid NOT NULL UNIQUE,
    CHECK ((recorded_value IS NULL) = (value_basis IS NULL))
);
-- Each time items leave, we save a new row so we can look up where they went.
CREATE TABLE outgoing (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    line_id bigint NOT NULL REFERENCES donation_line, action text NOT NULL CHECK (action IN ('Distributed','Donated','Discarded')),
    qty integer NOT NULL CHECK (qty > 0), event_date date NOT NULL, school_id bigint REFERENCES partner_school,
    destination text, notes text, recorded_by text NOT NULL, submission uuid NOT NULL UNIQUE,
    CHECK ((action='Distributed') = (school_id IS NOT NULL)),
    CHECK ((action='Donated') = (destination IS NOT NULL)),
    CHECK (destination IS NULL OR length(trim(destination)) > 0)
);
CREATE INDEX outgoing_line ON outgoing(line_id);
CREATE INDEX donation_donor ON donation(donor_id);
CREATE INDEX line_donation ON donation_line(donation_id);