# 0006: Finding subscriptions in email

- **Date:** 2026-12-29
- **Status:** Proposed. The parts work together with made-up emails and stand-ins for
  Google and the AI. Neither real service has been tried yet.

## What it does

On a schedule each person chooses, or when they press "Scan now", the server looks
through their email, has an AI pick out subscriptions, and adds them to a table with
their cost, how often they renew and the next renewal.

This was started before the [prototype](../prototype-plan.md) finished, so it follows the
prototype's rule: **made-up data and test Gmail accounts only**, until the prototype ends.
Signing in is real now ([0005](0005-accounts-and-privacy.md)), so this rule is about the app
being new, not about who can open it.

## How a scan works

1. **Search.** Gmail is searched for words such as "receipt" and "renewal" over the last
   400 days, which covers the last payment for anything paid yearly. Emails read before
   are left out.
2. **Read.** The AI gets the matching emails, up to 10 at a time and always from one
   sender. It answers with a fixed set of fields.
3. **Check.** The server drops anything that makes no sense, such as an unknown currency.
4. **Save.** New subscriptions are added, and known ones updated.

## Decisions

| Question | Decision | Why |
|---|---|---|
| What is the "agent"? | A model that answers one question at a time, with no tools. Our code does the searching and saving | [0001](0001-foundation.md#security-rules): email is untrusted |
| When does it run? | Off, daily or weekly, at a time the person picks. Off at first | [0001](0001-foundation.md#ai-started-by-hand-first-scheduled-later) |
| What if the server was off? | One scan when it is back, however many were missed | The server may sleep, see [0003](0003-movable-server-and-backups.md) |
| Does a person confirm each one? | It appears at once, marked "Not checked yet" until someone agrees. The mark returns if the cost, frequency or status changes | Useful at once, without treating the AI's answer as fact |
| Who sees it? | Only the person whose email it was, until they share it. Sharing cannot be undone | Email can reveal private things. [0005](0005-accounts-and-privacy.md#shared-and-private) says why there is no way back |
| What does signing out do to scans? | They pause while the person is signed out everywhere | See [Signing out](#signing-out) |
| What if it is wrong? | Remove it. It is not found again, and can be restored | [0004](0004-keep-data-someone-still-uses.md) |
| What if two people act at once? | An action on an outdated version is refused, and the person looks again | [0004](0004-keep-data-someone-still-uses.md) |
| Does it work offline? | The table can be seen offline. Changes need a connection | Keeps the first version small |

### Details that matter

- **Newer emails win,** whatever order they are read in. Older ones only fill gaps.
- **Another company's email cannot change a subscription.** It can only add details that
  are missing. Otherwise, anyone could send an email saying that yours was cancelled.
- **Next renewal.** If the known date has passed, the table counts on from it and says
  "Estimated". A subscription that ended without an email therefore still looks active.
  The "Last email" column is the clue.
- **Costs are limited.** A scan reads at most 100 emails, and none is read twice. If there
  are more, the next scan carries on.
- **Private by default.** This is the one exception to 0005, where entries are shared unless
  marked private. Nobody chose to add these. Once one is shared, later emails about it update
  what everyone sees. Removing it moves it to "Removed" for everyone, still shared.
- **Email text is not saved,** only which emails were read and what was found.

### Signing out

| What happens | Subscriptions on that device | Scans | Gmail connection |
|---|---|---|---|
| One device is signed out | Erased, as in [0005](0005-accounts-and-privacy.md#devices) | Carry on, if the person has another signed-in device | Kept |
| All are signed out, or the password is replaced | Erased | Pause. One missed scan runs after the person signs in again | Kept |

- The connection and schedule belong to the person, not to a device. The permission never
  leaves the server, so a lost device does not hold it.
- Scans pause because nobody could see or stop them. One that has already started finishes.
- **If someone else knew the password,** sign in with the new one, then check which Gmail
  address is connected and what was shared. Disconnect also tells Google to end the
  permission.

### Connecting to the AI

An API key comes first, instead of `claude -p`. It is the documented route, and the
command line would have to be installed and signed in inside the container. It can still
be added behind the same interface.

The default model is Claude Opus 5.6. Anthropic keeps what is sent to it for 30 days. If
one of its safety checks refuses an email, Anthropic passes that email to another Claude
model.

### Connecting to Gmail

- The app asks only for permission to read email.
- The permission is encrypted with a key kept in `.env`, outside the database. A
  [backup or handover](0003-movable-server-and-backups.md) must include that key, or
  everyone has to connect again.
- Google sends the person back to `/gmail-connected` at the app's own address. The server
  takes that address from its settings, never from a request. The real app builds it from
  `APP_DOMAIN`, the same setting its HTTPS address uses.
- Only the device that started connecting can finish, once, within 10 minutes.
- One Google project is set for the whole server, which is enough for the first person.
  0001 expects each person to have their own, so that needs adding for a second.

## Not included yet

- Correcting a detail by hand, or adding a subscription that is not in email.
- Reminders before a renewal, and monthly totals.
- Noticing that two people each have the same subscription. Both are listed.
- Telling apart two subscriptions with the same name in one person's email.
