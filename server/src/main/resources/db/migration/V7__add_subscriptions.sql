-- What people pay for regularly, entered by hand.
CREATE TABLE subscription (
    id                 uuid          PRIMARY KEY,
    name               text          NOT NULL CHECK (length(name) BETWEEN 1 AND 100),
    -- In the household's one currency. See family-hq.subscriptions.currency.
    cost               numeric(10,2) NOT NULL CHECK (cost >= 0),
    frequency          text          NOT NULL
        CHECK (frequency IN ('WEEKLY', 'MONTHLY', 'QUARTERLY', 'HALF_YEARLY', 'YEARLY')),
    -- Any one renewal, which may have passed. The rest are counted from it.
    renewal_date       date          NOT NULL,
    -- Of whoever last saved it. Decides when a day starts, and when to send reminders.
    time_zone          text          NOT NULL,
    -- Empty for no reminder.
    remind_days_before integer       CHECK (remind_days_before BETWEEN 0 AND 365),
    -- The renewal that the latest reminder is about.
    reminded_renewal   date,
    -- The only person who can see it, or empty when shared.
    private_to         uuid          REFERENCES household_member,
    added_by           uuid          NOT NULL REFERENCES household_member,
    -- Cancelled ones are no longer shown, but are kept.
    cancelled_at       timestamptz,
    cancelled_by       uuid          REFERENCES household_member,
    version            integer       NOT NULL DEFAULT 1
);

-- What another feature's reminder is about, such as a subscription. Empty for reminders
-- that people typed.
ALTER TABLE reminder ADD COLUMN about uuid;
CREATE INDEX ON reminder (about) WHERE done_at IS NULL;
