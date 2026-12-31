# 0001: Foundation

- **Date:** 2026-12-23
- **Status:** Proposed. Becomes Accepted when the [prototype](../prototype-plan.md) passes.

## Context

Family HQ is a self-hosted app for one household: calendar and reminders,
subscriptions, meals and email triage, with more features to come. Anyone may
run their own copy. The project provides no hosted service.

Requirements that shape the design:

- Works on macOS, Windows, Android and iPhone.
- Does not need a paid Apple developer membership.
- Stays useful when the server or the internet is unavailable.
- Can move to a new network or machine without router access.
- Keeps household data on hardware the household controls, apart from the
  exceptions listed under [Data that leaves the server](#data-that-leaves-the-server).

## Decisions

| Area | Decision | Confidence |
|---|---|---|
| Client | One installable web app (PWA) for every device: React, TypeScript, Vite | Prototype must confirm on iPhone |
| Server | One Java 25 / Spring Boot 4 application, split into modules by feature | High |
| Database | PostgreSQL, including its built-in full-text search | High |
| Offline sync | PowerSync, self-hosted | Prototype must confirm on iPhone |
| Reminders | Web Push from the server, plus a copy in Google Calendar | Prototype must confirm |
| Web address | A domain we own, pointing to a private address | Prototype must confirm, see [0002](0002-remote-access.md) |
| Remote access | Tailscale now, self-hosted Headscale later; no public ports | Accepted, see [0002](0002-remote-access.md) |
| Hosting | Docker Compose on one active home machine, movable to another | Prototype must confirm, see [0003](0003-movable-server-and-backups.md) |
| Calendar and email | Google Calendar and Gmail | Prototype must confirm account setup |
| AI | Cloud model, called only by the server, behind a replaceable interface | Prototype must confirm subscription use |

### Client: installable web app

Native iPhone apps need paid signing to be practical: free signing
[expires after 7 days](https://expo.dev/blog/apple-developer-program-explained-free-vs-paid).
Web Push for Home Screen web apps
[does not need a membership](https://webkit.org/blog/13878/web-push-for-web-apps-on-ios-and-ipados/).

What we give up:

- The web app cannot reliably schedule its own reminders while offline.
- The browser may delete local data. Installing to the Home Screen
  [improves the odds of keeping it](https://webkit.org/blog/14403/updates-to-storage-policy/)
  but is not a guarantee. The server copy is the real one.
- We should not count on buttons such as "Snooze" inside iPhone notifications.
  Tapping the notification opens a snooze screen instead.

A native Android wrapper can be added later without changing the server.

### Server: modular Spring Boot

One deployable application with a module per feature (`calendar`, `reminders`,
`subscriptions`, `meals`, `email`) over shared modules (`identity`, `sync`,
`notifications`, `ai`). Modules use each other's public interfaces, never each
other's tables. Spring Modulith can enforce this in tests, once its
compatibility with the chosen Spring Boot version is confirmed.

No separate search server: the data is small enough for PostgreSQL.

### Offline sync: PowerSync

Each device reads and writes a local SQLite database. PowerSync streams changes
down from PostgreSQL. Local changes are sent to a Spring endpoint that checks
permissions, validates and saves them.

- The server edition is
  [free to self-host](https://www.powersync.com/pricing), and the web SDK is
  [generally available](https://docs.powersync.com/resources/feature-status.md).
- Safari has a known database-opening bug. PowerSync
  [recommends `OPFSCoopSyncVFS`](https://docs.powersync.com/client-sdks/reference/javascript-web-storage)
  until it is fixed.
- Conflicts: changes to different fields are combined. If two people change the
  same field, both versions are kept as separate items. An edit beats a deletion.
  See
  [0004](0004-keep-data-someone-still-uses.md).

**Fallback:** a small custom sync (local queue of changes plus a "what changed
since" endpoint). The save endpoint is the same either way.

### Reminders: two delivery paths

1. **Web Push** from the server is the main path.
2. **Google Calendar copy** is the safety net. Reminders are written as calendar
   events with pop-up alerts, so the phone's calendar app should still
   alert if our server is down.

Google allows
[5 custom alerts per event, up to 4 weeks ahead](https://developers.google.com/workspace/calendar/api/v3/reference/events).
The "3-day escalating" preset has six (3 days, 1 day, 5 hours, 3 hours, 1 hour,
30 minutes), so the calendar copy drops the 5-hour one.

Google describes alerts as belonging to the signed-in user, so each person must
connect their own account to get them.

#### How Web Push works here

- The server encrypts each notification for one device. Google, Apple, Mozilla or
  Microsoft deliver it, but see only its size, its timing and our server's internet
  address.
- We wrote the encryption with Java's own cryptography instead of using the
  [usual Java library](https://github.com/web-push-libs/webpush-java), which is built
  for Java 8 and brings several older dependencies. It is tested against the example
  in [the standard](https://www.rfc-editor.org/rfc/rfc8291).
- The server sends only to known push services, never to an address a browser makes up.
- Unsent notifications wait in the database and are retried for a day, so restarting
  the server does not lose them.
- The app's notification key is kept in the database. Restoring a database without it
  means turning notifications on again on every device.

#### Private titles

Each reminder has a real title and an optional **outside title**, used in Google
Calendar and in notifications. The outside title can be:

- the same as the real title (default),
- a generic title, such as "Reminder", with an optional phrase that only its
  owner would recognise, or
- any custom text.

A default can be set per person and per category. The real title of a disguised
reminder never leaves the server except through sync to permitted devices.

### Remote access and hosting

See [0002](0002-remote-access.md) for remote access and
[0003](0003-movable-server-and-backups.md) for hosting and backups.

- If Tailscale's own HTTPS is ever used, machine names are
  [published in a public certificate log](https://tailscale.com/docs/how-to/set-up-https-certificates),
  so use neutral ones.
- **The web address must stay the same when the server moves.** Installed apps,
  local data, passkeys and push permissions are all tied to it.

### Google accounts

Google's
[Personal mode](https://support.google.com/cloud/answer/15549945) avoids app
verification and the 7-day login expiry, but works only for the account that
created the project. Each person therefore creates their own Google Cloud
project, and the app stores Google credentials per person.

One person connects Gmail at first. Others can be added later.

### AI: started by hand first, scheduled later

Summaries start when a person presses a button. The same job can later run on a
schedule, which is off by default. Each run has a limit on the number of emails,
and an email is never summarized twice unless asked.

Two interchangeable connections:

1. **Claude Code command line (`claude -p`)**, signed in by the server's owner
   with their own subscription. This
   [draws from the plan's normal limits](https://support.claude.com/en/articles/15036540-use-the-claude-agent-sdk-with-your-claude-plan).
2. **API key**, billed by use. This is the documented route for anything offered
   to other people.

Anthropic's [rules](https://code.claude.com/docs/en/legal-and-compliance) describe
subscriptions as being for ordinary, individual use, and tell developers building
products to use an API key. They do not directly address a personal, self-hosted
app. The app must therefore never ask for, store or share Claude sign-in details,
and must work with an API key if the rules change.

The API key was built first. See [0006](0006-finding-subscriptions.md).

The feature is optional. Everything else works without it.

## Security rules

- No public ports on the home machines. Being on the private network is not enough: each person also
  signs in. See [0005](0005-accounts-and-privacy.md).
- Every record is shared unless the person who added it marks it private. The server enforces
  this for both sync and saves.
- Google tokens are encrypted, kept on the server and never synced to devices.
- Request the narrowest Google permissions that work. Email starts read-only.
- Email text is untrusted. The model that reads it gets no tools and returns only
  a fixed set of fields. A person confirms any resulting action.
- The server disk is encrypted. Backups are encrypted before leaving the machine,
  and restores are tested.
- Laptops and PCs use full-disk encryption, because we have not found an
  encryption option for the browser's local database.
- The repository holds no secrets, personal notes or real data. Secret scanning
  runs before commits and in CI.

## Data that leaves the server

| Recipient | What it receives |
|---|---|
| Google | Calendar copies of reminders, using the outside title; Gmail already holds the email |
| AI provider | Text of emails that match a search for payments and renewals, and later recipes and receipts |
| Push services | Encrypted notification contents, plus timing and device address |
| Domain and DNS provider | The domain name, the server's private address and the owner's contact details |
| Tailscale | Device names, addresses and connection details; encrypted traffic when a relay is needed |

## Alternatives considered

- **Expo, Capacitor or Flutter:** better reminders and storage, but iPhone use
  realistically needs paid Apple signing.
- **TypeScript server:** one language throughout, but gives up existing Spring
  experience for little gain.
- **Server-rendered pages:** simplest with Spring, but cannot work offline.
- **Rented server:** better uptime, but places data on a provider's hardware. The
  same Docker setup can move there temporarily if needed.
- **End-to-end encryption:** would stop the server from processing email or
  suggesting meals.

## Reconsider if

- The iPhone loses local data or misses notifications in normal use.
- Paying for Apple signing becomes acceptable.
- More than six people need access, the
  [limit of Tailscale's free plan](https://tailscale.com/blog/pricing-v4).
