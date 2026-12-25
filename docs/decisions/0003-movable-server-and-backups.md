# 0003: Movable server and backups

- **Date:** 2026-12-23
- **Status:** Proposed. Becomes Accepted when the [prototype](../prototype-plan.md) passes.

## Context

At first the server alternates between a Windows PC and a Mac laptop. Later it
moves to a dedicated always-on machine. Backups must stay under the household's
control, with no cloud backup provider.

## Decision: one active server, moved by an explicit handover

Only one machine is the server at a time. Both have the same Docker setup, but
the standby's app and database stay stopped.

A handover command will:

1. Stop accepting changes on the active machine.
2. Export the database and server keys as one encrypted file.
3. Copy it to the other machine over the private network and verify it.
4. Raise the **server generation number** and start the new server.
5. Point the web address at the new machine by updating DNS.

If any step before 4 fails, the original machine resumes.

Details that matter:

- **Never run both.** Two active servers would accept different changes that
  cannot be merged safely. Devices remember the highest generation number they
  have seen and refuse to sync with an older server.
- **Use a database export, not a copy of the data folder.** The machines may have
  different processor types, and PostgreSQL's files are not portable between them.
- **Move the keys too:** token encryption, sign-in and push keys. Without them,
  everyone must reconnect. PowerSync's own storage can be rebuilt.
- **Both computers stay on the private network.** Each keeps its own private
  address, and only the DNS record changes.

### If the active machine dies

Restore the latest backup on the other machine. Changes made since that backup
may be lost, so backups should be frequent. The generation number keeps the old
machine from being used by mistake if it comes back.

### While no machine is always on

Reminders, email checks and sync pause whenever the active machine sleeps.
Devices still work offline. Until there is a dedicated machine, **every timed
reminder is copied to Google Calendar**, not just urgent ones.

## Decision: household-controlled backups

| Location | How it works | Role |
|---|---|---|
| The other computer | Automatic encrypted copy whenever both are on | Main backup |
| External drive | Encrypted copy when connected; ideally kept at another location | Protects against theft, fire and malware |
| Phones | A person downloads the encrypted file | Optional extra |

- **Phones cannot be automatic backups.** A web app cannot reliably save files in
  the background.
- **Synced data is not a backup.** A mistaken deletion syncs everywhere, and each
  device holds only what its user may see.
- Files are encrypted before they are copied. The recovery key is kept in a
  password manager and on paper, never beside the backups.
- Suggested retention: 24 hourly, 7 daily, 4 weekly and 6 monthly.
- The app shows when the last good backup was made and warns if it is too old.
- Restores are tested automatically on a schedule.
