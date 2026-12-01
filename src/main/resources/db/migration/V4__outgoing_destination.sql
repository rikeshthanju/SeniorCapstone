-- A listed school or a written destination identifies the recipient.
ALTER TABLE outgoing
    DROP CONSTRAINT outgoing_school_by_action,
    DROP CONSTRAINT outgoing_check1,
    ADD CONSTRAINT outgoing_recipient CHECK (
        (action IN ('Donated', 'Distributed')
            AND (school_id IS NOT NULL OR destination IS NOT NULL))
        OR (action = 'Discarded' AND school_id IS NULL AND destination IS NULL)
    );
