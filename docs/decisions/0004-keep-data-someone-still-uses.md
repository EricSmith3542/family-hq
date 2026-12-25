# 0004: Keep data someone still uses

- **Date:** 2026-12-24
- **Status:** Principle accepted. The method is confirmed by step 3 of the
  [prototype](../prototype-plan.md).

## Principle

**When one person removes something and another person is still using it, keep it.**

Editing an item shows that someone still needs it. Losing data a family member
relies on is worse than keeping something another member no longer wants, because
an unwanted item can always be deleted again.

This applies to every feature, not only lists. When a design has to choose between
losing data and keeping too much, keep it and tell people what happened.

## Deleting and editing

| What happened | Result |
|---|---|
| Deleted, and nobody else changed it | Deleted |
| Deleted on one device, edited on another that had not yet seen the deletion | Kept, with the edit |
| The same, but the deletion reaches the server last | Kept, with the edit |
| Edited on a device that was offline until after the item was permanently removed | Recreated from that device's copy |
| Edited and then deleted by the same device | Deleted |

- Any change counts as an edit, including ticking an item off.
- The order in which devices reconnect must not change the result.
- The person who deleted the item is told that it was kept, who edited it, and can
  delete it again.
- Deleting something that contains other items, such as a whole list, follows the
  same rule: if someone edited an item inside it, the list and that item are kept.

## Removing deleted items

1. A deleted item disappears from every device as it syncs. It can be restored for
   30 days.
2. After 30 days, a daily job permanently removes it from the database.
3. "Delete permanently" skips the wait. A later edit from a device that had not
   seen the deletion still brings the item back.
4. Backups keep the item until they expire, about six months under
   [0003](0003-movable-server-and-backups.md).

## Method

PowerSync's documentation describes
[deletes always winning](https://docs.powersync.com/handling-writes/handling-update-conflicts)
as the usual behaviour. Our save endpoint decides instead:

- **A deletion is sent as a change that sets `deleted_at`,** along with the item
  version the device last received from the server. If someone else has changed the
  item since that version, the deletion is refused.
- **An edit to a deleted item clears `deleted_at`** and applies the edit.
- **An edit includes the device's full copy of the item,** so the server can
  recreate one that has been permanently removed. PowerSync sends only
  [changed fields](https://docs.powersync.com/handling-writes/write-path/concepts)
  by default. It also holds back downloads while changes are waiting to upload, so
  the full copy should still be on the device. The prototype must confirm this.
- **A device's own earlier changes do not count as someone else's.** Otherwise,
  editing and then deleting an item while offline would wrongly keep it.
- Permission checks still come first. An edit cannot restore an item the person is
  not allowed to change.

## Open question

When two people edit the same field of the same item, the last one received
currently replaces the other. The replaced value could be kept in a short history.
