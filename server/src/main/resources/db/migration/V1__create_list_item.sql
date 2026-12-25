CREATE TABLE list_item (
    -- Created by the device, so items can be added while offline.
    id         uuid        PRIMARY KEY,
    title      text        NOT NULL CHECK (length(trim(title)) BETWEEN 1 AND 500),
    done       boolean     NOT NULL DEFAULT false,
    -- Set when someone deletes the item. It can be restored for 30 days, and an
    -- edit from someone who had not seen the deletion restores it automatically.
    deleted_at timestamptz,
    -- Raised by the server on every save.
    version    integer     NOT NULL
);
