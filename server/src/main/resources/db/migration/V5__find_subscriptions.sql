-- V4 belongs to reminders, which were built at the same time on another branch.

-- What someone pays for regularly, as found in their email.
CREATE TABLE subscription (
    id                uuid          PRIMARY KEY,
    -- Whose email it was found in. Only they can see it, unless they share it.
    owner_id          uuid          NOT NULL REFERENCES household_member,
    shared            boolean       NOT NULL DEFAULT false,
    name              text          NOT NULL CHECK (length(name) BETWEEN 1 AND 100),
    -- Empty when the emails do not say.
    cost              numeric(12,2) CHECK (cost >= 0),
    currency          text          CHECK (length(currency) = 3),
    frequency         text          CHECK (frequency IN ('WEEKLY', 'MONTHLY', 'QUARTERLY', 'HALF_YEARLY', 'YEARLY')),
    -- A renewal we know of, which may have passed. Devices work out the next one.
    renewal_date      date,
    -- True when worked out from a payment, rather than stated in an email.
    renewal_estimated boolean       NOT NULL DEFAULT false,
    -- False once an email says it was cancelled.
    active            boolean       NOT NULL,
    -- The newest email about it, so that older ones do not overwrite its details.
    sender            text          NOT NULL,
    last_email_at     timestamptz   NOT NULL,
    found_at          timestamptz   NOT NULL DEFAULT now(),
    -- Set when a person agrees that the details are right. Cleared if they change.
    confirmed_at      timestamptz,
    -- Removed ones are kept, so they can be restored and are not found again.
    removed_at        timestamptz,
    removed_by        uuid          REFERENCES household_member,
    -- Raised whenever something changes that a person should see before removing it.
    version           integer       NOT NULL DEFAULT 1
);

CREATE UNIQUE INDEX ON subscription (owner_id, lower(name));

-- When to look through one person's email, and how the last time went.
CREATE TABLE email_scan (
    member_id      uuid        PRIMARY KEY REFERENCES household_member,
    repeats        text        NOT NULL DEFAULT 'OFF' CHECK (repeats IN ('OFF', 'DAILY', 'WEEKLY')),
    -- Monday is 1. Used only for WEEKLY.
    day_of_week    integer     NOT NULL DEFAULT 1 CHECK (day_of_week BETWEEN 1 AND 7),
    time_of_day    time        NOT NULL DEFAULT '07:00',
    time_zone      text        NOT NULL DEFAULT 'UTC',
    -- Pressing "Scan now" sets this to now. Empty when nothing is planned.
    next_scan_at   timestamptz,
    -- Set only while a scan is running.
    started_at     timestamptz,
    finished_at    timestamptz,
    emails_read    integer     NOT NULL DEFAULT 0,
    emails_skipped integer     NOT NULL DEFAULT 0,
    found          integer     NOT NULL DEFAULT 0,
    -- Whether the last scan stopped at its limit, with more emails to read.
    more_waiting   boolean     NOT NULL DEFAULT false,
    -- Why the last scan stopped early, if it did.
    problem        text
);

CREATE INDEX ON email_scan (next_scan_at);

-- Emails already read, so that none is sent to the AI twice. Holds no email text.
CREATE TABLE scanned_email (
    member_id  uuid        NOT NULL REFERENCES household_member,
    email_id   text        NOT NULL,
    scanned_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (member_id, email_id)
);

-- Permission to read one person's Gmail. Never sent to devices.
CREATE TABLE google_connection (
    member_id     uuid        PRIMARY KEY REFERENCES household_member,
    email_address text        NOT NULL,
    -- Encrypted with a key that is kept outside the database.
    refresh_token bytea       NOT NULL,
    connected_at  timestamptz NOT NULL DEFAULT now()
);
