-- Replace the old school rule so donations can also go to a school.
ALTER TABLE outgoing DROP CONSTRAINT outgoing_check;

-- A school is required for distributions, optional for donations, and empty for discards.
ALTER TABLE outgoing ADD CONSTRAINT outgoing_school_by_action CHECK (
    (action = 'Distributed' AND school_id IS NOT NULL)
    OR action = 'Donated'
    OR (action = 'Discarded' AND school_id IS NULL)
);