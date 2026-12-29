# 0004: Keep data someone still uses

- **Date:** 2026-12-24
- **Status:** Accepted. Step 3 of the [prototype](../prototype-plan.md) confirmed the
  method in desktop browsers. iPhone checks are still to come.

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
- Everyone else sees a short list of what was deleted and by whom when their device
  next syncs, and can keep any of it. Keeping an item counts as using it.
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
- **Each deletion creates a message for everyone else,** with enough detail to bring
  the item back. The messages are withdrawn if the item returns.
- **An edit includes the device's full copy of the item,** so the server can
  recreate one that has been permanently removed. PowerSync sends only
  [changed fields](https://docs.powersync.com/handling-writes/write-path/concepts)
  by default, so the copy is saved with the edit when the person makes it.
- **Every change has its own ID,** which the server records. A change that is sent
  again, because the reply was lost, is ignored.
- **A change that can never be saved,** such as one with an empty title, is dropped,
  and the person is told. Refusing it would hold back everything after it. Any other
  failure keeps the change on the device, and it is sent again.
- **A device's own earlier changes do not count as someone else's.** Otherwise,
  editing and then deleting an item while offline would wrongly keep it.
- Permission checks still come first. An edit cannot restore an item the person is
  not allowed to change.

## Two people editing the same item

This applies when the second person had not yet seen the first person's edit.

| What changed | Result |
|---|---|
| Different fields, such as one renames it and the other ticks it off | One item with both changes |
| The same field, to the same value | One item |
| The same field, to different values | Two items, each with its editor's name added to the title |
| The same field, by one person on two devices | One item, with the last change received |

For example, if Alex renames "Milk" to "Oat milk" and Sam renames it to "Soy milk",
the list shows "Oat milk (Alex)" and "Soy milk (Sam)".

- The first edit to reach the server keeps the original item. The second becomes a
  new item.
- The new item records which item it was copied from, so a later merge feature can
  find the pair.
- Sending the same edit twice must not create another copy.
- Features that add things up or send reminders must allow for copies. For
  example, a copied subscription must not count twice in a monthly total.

## Later: merging copies

**Not part of the prototype or the early product.** People tidy up copies by
editing or deleting them until this exists.

A merge feature would show copies side by side, let someone choose what to keep
from each, and combine them into one item. It must follow the principle above:
nothing is discarded without a person choosing it.
