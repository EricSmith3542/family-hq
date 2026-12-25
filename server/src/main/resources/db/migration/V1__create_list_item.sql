CREATE TABLE list_item (
    -- Created by the device, so items can be added while offline.
    id         uuid        PRIMARY KEY,
    title      text        NOT NULL CHECK (length(trim(title)) BETWEEN 1 AND 500),
    done       boolean     NOT NULL DEFAULT false,
    -- Deleted items are marked, not removed, so an offline device cannot bring
    -- one back.
    deleted_at timestamptz,
    -- Raised by the server on every save.
    version    integer     NOT NULL
);
