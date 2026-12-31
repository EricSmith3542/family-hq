CREATE UNIQUE INDEX ON household_member (lower(name));

-- Kept apart from household_member, which is copied to people's devices. Someone
-- without a row here cannot sign in.
CREATE TABLE password (
    member_id       uuid        PRIMARY KEY REFERENCES household_member ON DELETE CASCADE,
    hash            text        NOT NULL,
    -- Tries since the last successful sign-in.
    failed_attempts integer     NOT NULL DEFAULT 0,
    locked_until    timestamptz
);

-- A browser or phone that is signed in. Signing it out removes the row.
CREATE TABLE device (
    id           uuid        PRIMARY KEY,
    member_id    uuid        NOT NULL REFERENCES household_member ON DELETE CASCADE,
    name         text        NOT NULL CHECK (length(name) BETWEEN 1 AND 60),
    key_hash     bytea       NOT NULL UNIQUE,
    signed_in_at timestamptz NOT NULL DEFAULT now(),
    last_used_at timestamptz NOT NULL DEFAULT now()
);

-- Notifications stop when the device is signed out. The existing rows belong to no
-- signed-in device, so notifications need turning on again.
DELETE FROM push_subscription;
ALTER TABLE push_subscription
    ADD COLUMN device_id uuid NOT NULL REFERENCES device ON DELETE CASCADE;

-- private_to is empty for shared entries, here and in every later feature.
ALTER TABLE list_item
    ADD COLUMN private_to uuid REFERENCES household_member,
    ADD COLUMN added_by   uuid REFERENCES household_member,
    ADD COLUMN changed_by uuid REFERENCES household_member,
    ADD COLUMN changed_at timestamptz;

-- Older items know who last changed each field, but not when.
UPDATE list_item SET changed_by =
    CASE WHEN done_version > title_version THEN done_member_id ELSE title_member_id END;

ALTER TABLE reminder RENAME COLUMN member_id TO added_by;
ALTER TABLE reminder ADD COLUMN private_to uuid REFERENCES household_member;
-- Until now, nobody else could see them.
UPDATE reminder SET private_to = added_by;

-- Who made each change, and from where. Empty for changes saved before accounts. The
-- device may since have been signed out, so device_id is not a foreign key.
ALTER TABLE saved_change
    ADD COLUMN member_id uuid REFERENCES household_member,
    ADD COLUMN device_id uuid,
    ADD COLUMN type      text,
    ADD COLUMN target_id uuid;
