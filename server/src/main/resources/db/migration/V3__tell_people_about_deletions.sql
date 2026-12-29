-- Who last chose to keep the item after it was deleted. Like the title_ and done_
-- columns, this stops a late deletion from someone who has not seen that choice.
ALTER TABLE list_item
    ADD COLUMN kept_version   integer,
    ADD COLUMN kept_member_id uuid REFERENCES household_member,
    ADD COLUMN kept_device_id uuid;

-- DELETED tells one person that someone else deleted an item. It holds enough to
-- bring the item back, even after the item itself is permanently removed.
ALTER TABLE notice
    ADD COLUMN item_id      uuid,
    ADD COLUMN item_done    boolean,
    ADD COLUMN item_version integer,
    DROP CONSTRAINT notice_kind_check,
    ADD CONSTRAINT notice_kind_check CHECK (kind IN ('KEPT', 'REJECTED', 'DELETED')),
    ADD CONSTRAINT notice_deleted_has_item CHECK (kind <> 'DELETED'
        OR (item_id IS NOT NULL AND item_done IS NOT NULL AND item_version IS NOT NULL));

CREATE INDEX ON notice (item_id);
