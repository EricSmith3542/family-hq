# 0005: Accounts and privacy

- **Date:** 2026-12-30
- **Status:** Accepted

## Goal

Know who made each change, let people keep entries private, and make a lost or stolen
device useless even while it is still on the Tailscale network. The household has two
people, so creating accounts can be basic.

## Accounts and signing in

- An account is a **name and a password**. Nothing else is needed.
- Accounts are created, and forgotten passwords replaced, by running a command on the
  server computer. The web app never offers this, so a stolen signed-in device cannot
  be used to get into anyone's account.
- After 10 wrong passwords in a row, that name must wait before trying again: one
  minute at first, then longer, up to 15 minutes. Devices already signed in carry on.
- Passwords have at least 12 characters and are stored only as a bcrypt hash.

**Why not passkeys?** They are tied to one web address, so they would not work at
`127.0.0.1`, and moving them between Apple, Google and Windows devices takes extra
steps. On a stolen phone, a passkey is also protected only by the phone's own PIN.
They can be added later without changing anything else here.

## Devices

- Signing in creates a **device** that belongs to one account. An account can have any
  number of devices.
- The browser keeps a random key for its device in a cookie that the page's own code
  cannot read. The server stores only a hash of it. The device stays signed in until
  someone signs it out, or it goes unused for 400 days, the longest a browser keeps a
  cookie.
- The key is exchanged for a token that lasts 10 minutes. Every request checks that
  the device is still signed in, so signing one out does not wait for that.
- **Any signed-in person can sign out any device in the household, after entering their
  own password.** If someone's only phone is stolen, the other person can sign it out from
  any device they are signed in on, even while their name must wait on the sign-in page.
  Whoever has the stolen phone cannot do the same without the password.
- Wrong passwords here have the same limit and waits as above, but are counted **for the
  device they are typed on**. A stolen phone cannot be used to guess the password, and
  its wrong tries do not make other devices or the sign-in page wait.
- If the app refuses, or the password is forgotten, there are two other ways. Run the
  account command on the server computer for the lost device's owner, which signs out
  **all** of that person's devices. Or remove the lost device from Tailscale, so it can
  no longer reach the app. Its copy of the data then stays on it, as when it is offline.
- Signing out the device in your hand needs no password.

What happens to a device that someone else signs out:

| When | Result |
|---|---|
| Immediately | It cannot save or load anything, and gets no more notifications |
| Within seconds, if it is online | Its copy of the data is erased and it shows the sign-in page |
| If it is offline | It keeps what it already had until it next connects |

- Changes it had not sent are lost. Keeping them would mean keeping data on a device
  that may be in the wrong hands.
- **Data already on an offline device is protected only by that device's own lock and
  disk encryption.** Every device should have both.

## Shared and private

- **Everything is shared unless the person adding it marks it private.** Each feature
  offers that choice for its own entries.
- A private entry is visible only to the person who added it. That includes sync, saves,
  notifications and messages about deletions.
- A private entry can be shared later. A shared entry cannot be made private, because
  that would take it away from people who may be using it
  ([0004](0004-keep-data-someone-still-uses.md)). Delete it and add it again instead.
- Someone with access to the server computer can read everything in its database.

**For each new feature:** give its table a `private_to` column, empty when shared.
Check it in every query on the server, and give sync one stream for shared rows and one
for private rows, as `sync/streams.yaml` does for lists.

Reminders follow the same rule. A shared reminder notifies everyone, and snoozing or
finishing it does so for everyone.

## Who changed what

- Each list item shows who added it, or who last changed it and when.
- The server also records the person, device, time and kind of every saved change to a
  list. It is not shown in the app yet.
- The name always comes from the signed-in device, never from what the device claims.

## Work plan

1. Accounts, devices, signing in and out, and the account command.
2. Tie saves, reminders and notifications to the signed-in device.
3. Private list items and reminders, enforced by the server and by sync.
4. Sign-in page, device menu, private option and "changed by" in the web app.
5. Remove the made-up people. Test with real browsers, including a stolen device.
