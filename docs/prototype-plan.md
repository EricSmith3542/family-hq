# Prototype plan

The prototype exists to prove or disprove the risky parts of
decisions [0001](decisions/0001-foundation.md),
[0002](decisions/0002-remote-access.md),
[0003](decisions/0003-movable-server-and-backups.md) and
[0004](decisions/0004-keep-data-someone-still-uses.md). It is not the first version of the
product. Use made-up data throughout, including test emails.

## Scope

One shared list, one private list, and one reminder, on all four device types:
macOS, Windows, Android and iPhone.

Not included: subscriptions, meals, visual design, or email beyond the checks in
steps 5 and 7.

## Steps

Riskiest first. Stop and revisit the decision if a step fails.

**Order of work.** Steps 1 and 3 begin on one computer, where two browsers stand in
for two people's devices. Tailscale, chosen in
[0002](decisions/0002-remote-access.md), comes next, because it gives the server one
address on any network. The domain follows. Checks that need a phone wait until
then.

The app accepts connections only from its own computer, and later only through
Tailscale. It never relies on the local Wi-Fi being private.

### 1. Reachable app

Spring Boot, PostgreSQL, Caddy and a minimal React app in Docker Compose, served
over HTTPS from a test subdomain.

- [x] Installs and opens on all four devices.
- [ ] The certificate is issued and renewed with no public ports open.
- [ ] The name resolves on every device. Record any that need a DNS change.
- [ ] Works over mobile data.
- [ ] Is not reachable from a device outside the private network, including one on
      the same Wi-Fi.

### 2. Notifications

Web Push sent on a schedule by the server.

Built, with a simple reminder form and snooze screen. One reminder reached a Mac, a
Windows PC, an iPhone and an Android phone.

- [x] Arrives on all four devices with the app closed.
- [ ] Still arrives on iPhone after a restart, and after a week without opening
      the app.
- [ ] Tapping it opens the snooze screen, and snoozing works.
- [ ] Record whether action buttons appear on each device.

### 3. Offline sync

Add PowerSync and the Spring save endpoint. The ticked checks passed with two Chrome
browsers on one computer, and are repeated by `npm run test:browser`. Repeat them by
hand on phones once the app is reachable from them.

- [x] The app opens and shows its data in airplane mode.
- [x] Offline edits on two devices both arrive after reconnecting.
- [x] Two people changing the same field get two items, each with its editor's name
      in the title. Retrying the upload does not add a third.
- [x] Two people changing different fields get one item with both changes.
- [x] An item nobody else edited stays deleted after an offline device reconnects.
- [x] An item deleted on one device and edited on another is kept with the edit,
      whichever device reconnects first.
- [x] An edit from a device that was offline during permanent removal recreates the
      whole item.
- [x] Editing and then deleting an item on one offline device deletes it.
- [x] The person who deleted a kept item is told.
- [x] Someone coming back online sees what others deleted, and can keep it.
- [ ] iPhone survives repeated reloads, force-quits and a week unused without
      losing unsent changes.

If only PowerSync fails, try the custom sync fallback before changing the client.

### 4. Accounts and privacy

Two test users. The rules are in
[0005](decisions/0005-accounts-and-privacy.md). The ticked checks are repeated by
`npm run test:browser`.

- [x] Neither can see or change the other's private list, including by calling
      the server directly.
- [x] The private list never appears in the other user's local database.
- [x] Removing a device's access stops it from syncing.

### 5. Google

One Google Cloud project in Personal mode.

- [ ] Personal mode permits the Calendar and read-only Gmail permissions.
- [ ] Sign-in works with the test subdomain.
- [ ] Access still works after 8 days without signing in again.
- [ ] With the server off, a calendar copy still alerts on iPhone and Android,
      including in airplane mode.
- [ ] A second person can complete the setup from written instructions.

### 6. Handover and recovery

- [ ] Hand over from Windows to Mac and back without losing changes.
- [ ] The web address stays the same, and installed apps, sign-in and
      notifications still work.
- [ ] Changes made offline before a handover arrive afterwards.
- [ ] Devices refuse to sync with an outdated server that is started by mistake.
- [ ] A failed handover leaves the original server working.
- [ ] Restore an encrypted backup with the original machine switched off.
- [ ] Run the server from a different network with no router changes.

### 7. AI connection

- [ ] Summarize 10 made-up emails through `claude -p`, started by a button.
- [ ] Record how much of the subscription limit this uses.
- [ ] Tools are disabled, and an email containing instructions cannot cause
      anything beyond a wrong summary.
- [ ] A reached limit or expired sign-in gives a clear message.
- [ ] Switching to an API key needs only a settings change.

### 8. Tailscale

- [ ] All four devices join, and a removed device loses access.
- [ ] Devices can reach only the app's HTTPS port on the server computers.
- [ ] The app works through our own domain, with no `ts.net` address in use.
- [ ] It works on mobile data, both directly and through a relay.
- [ ] Record battery use on both phones over a normal day.
- [ ] Record whether the phones stay connected without being reopened.

## Outcome

Record the results in each decision, then mark it Accepted or replace it.

| Result | Next step |
|---|---|
| All pass | Start the foundation |
| Step 2 fails on iPhone, step 5 passes | Use Google Calendar for iPhone reminders |
| Steps 2 and 5 both fail on iPhone | Reconsider paid Apple signing |
| Devices cannot resolve the domain in step 1 | Change DNS on those devices, or use the network tool's own DNS |
| Step 8 fails | Try NetBird's hosted plan with the same web address |
| Step 7 fails | Use an API key, or postpone summaries |
| Step 3 fails with both sync options | Limit iPhone to offline reading, or reconsider native |

## After the prototype

1. **Foundation:** accounts, sharing, restoring and clearing deleted items (and old
   notices and change IDs), backups, tests, CI and secret scanning.
2. **Subscription management,** including the basic payment and cancellation
   reminders it needs. Finding subscriptions in email was
   [started early](decisions/0006-finding-subscriptions.md).
3. **Reminders and calendar,** including escalating presets, and choosing a specific
   date and time for a reminder from a calendar.
4. **Meals:** recipes first, then receipts and suggestions.
5. **Email triage.**

Noted for later, with no date: [merging copies](decisions/0004-keep-data-someone-still-uses.md#later-merging-copies)
of items that two people edited at once.

Documentation automation can start with the foundation, using decision records
as its source.
