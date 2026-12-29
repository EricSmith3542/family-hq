CREATE TABLE household_member (
    id   uuid PRIMARY KEY,
    name text NOT NULL UNIQUE
);

-- For each field: the item version that set it, and the person and device it came
-- from. This is how the server knows whether someone's change was made without
-- seeing another person's.
ALTER TABLE list_item
    ADD COLUMN title_version       integer NOT NULL,
    ADD COLUMN title_member_id     uuid    NOT NULL REFERENCES household_member,
    ADD COLUMN title_device_id     uuid    NOT NULL,
    ADD COLUMN done_version        integer NOT NULL,
    ADD COLUMN done_member_id      uuid    NOT NULL REFERENCES household_member,
    ADD COLUMN done_device_id      uuid    NOT NULL,
    ADD COLUMN deleted_by          uuid    REFERENCES household_member,
    -- Set on a copy made because two people changed the same field. The original
    -- may since have been removed, so copy_of is not a foreign key.
    ADD COLUMN copy_of             uuid,
    ADD COLUMN copied_by           uuid    REFERENCES household_member,
    ADD COLUMN copied_from_version integer,
    -- Later changes from the same person, made without seeing the other person's
    -- edit, go to their existing copy instead of making another.
    ADD UNIQUE (copy_of, copied_by, copied_from_version);

-- Changes already saved, so that sending one again has no effect.
CREATE TABLE saved_change (
    id       uuid        PRIMARY KEY,
    saved_at timestamptz NOT NULL DEFAULT now()
);

-- Things to tell one person, such as "your deleted item was kept".
CREATE TABLE notice (
    id           uuid        PRIMARY KEY,
    member_id    uuid        NOT NULL REFERENCES household_member,
    kind         text        NOT NULL CHECK (kind IN ('KEPT', 'REJECTED')),
    item_title   text        NOT NULL,
    -- Who edited the item that was kept.
    other_name   text,
    created_at   timestamptz NOT NULL DEFAULT now(),
    dismissed_at timestamptz
);
