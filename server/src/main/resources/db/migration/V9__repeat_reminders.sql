-- How a reminder repeats. All empty for one that happens once.
ALTER TABLE reminder
    ADD COLUMN repeat_every integer CHECK (repeat_every BETWEEN 1 AND 999),
    ADD COLUMN repeat_unit  text CHECK (repeat_unit IN ('DAYS', 'WEEKS', 'MONTHS', 'YEARS')),
    -- The first round, on the clock in time_zone. The rest are counted from it.
    ADD COLUMN starts_at    timestamp,
    ADD COLUMN time_zone    text,
    -- The round after the current one. due_at can differ from its round, when snoozed.
    ADD COLUMN next_at      timestamptz,
    ADD CHECK (num_nonnulls(repeat_every, repeat_unit, starts_at, time_zone, next_at) IN (0, 5));

CREATE INDEX ON reminder (next_at) WHERE done_at IS NULL;
