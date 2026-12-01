-- Keep archived items and their history. Existing items start out active.
ALTER TABLE donation_line
    ADD COLUMN archived boolean NOT NULL DEFAULT false,
    -- The revision helps prevent two people from overwriting each other's changes.
    ADD COLUMN revision bigint NOT NULL DEFAULT 0;