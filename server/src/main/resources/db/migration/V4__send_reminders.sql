-- Proves to Google, Apple and others that notifications come from this app. Devices
-- are tied to it, so it is kept here, where it moves and is backed up with the data.
CREATE TABLE push_key (
    only_one    boolean PRIMARY KEY DEFAULT true CHECK (only_one),
    public_key  bytea   NOT NULL,
    private_key bytea   NOT NULL
);

-- Where to send one person's notifications on one of their devices.
CREATE TABLE push_subscription (
    id         uuid        PRIMARY KEY,
    member_id  uuid        NOT NULL REFERENCES household_member,
    endpoint   text        NOT NULL UNIQUE,
    -- The device's keys. Only that device can read what is encrypted with them.
    device_key bytea       NOT NULL,
    auth       bytea       NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

-- Notifications waiting to be sent. Each is removed once sent or out of date.
CREATE TABLE push_message (
    id              uuid        PRIMARY KEY,
    subscription_id uuid        NOT NULL REFERENCES push_subscription ON DELETE CASCADE,
    content         text        NOT NULL,
    expires_at      timestamptz NOT NULL,
    attempts        integer     NOT NULL DEFAULT 0,
    next_attempt_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX ON push_message (next_attempt_at);

CREATE TABLE reminder (
    id          uuid        PRIMARY KEY,
    member_id   uuid        NOT NULL REFERENCES household_member,
    title       text        NOT NULL CHECK (length(title) BETWEEN 1 AND 200),
    due_at      timestamptz NOT NULL,
    -- Cleared when the reminder is snoozed, so that it is sent again.
    notified_at timestamptz,
    done_at     timestamptz
);

CREATE INDEX ON reminder (due_at) WHERE notified_at IS NULL AND done_at IS NULL;
