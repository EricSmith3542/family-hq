# Family HQ

A self-hosted app for one household. It is an early prototype: use made-up data
only.

- [Decisions](docs/decisions/0001-foundation.md) and the
  [prototype plan](docs/prototype-plan.md)
- Working on the code: [server](server/README.md) and [web app](web/README.md)

## Run the whole app

You need Docker, with Docker running.

**First time only,** create a random database password in a file that Git ignores:

```sh
[ -e .env ] || echo "DB_PASSWORD=$(openssl rand -hex 24)" > .env
```

**Just trying it, or testing changes?** Use the [preview copy](#preview-copy), which needs
no more setup.

**To use it for real,** set up its [HTTPS address](#use-it-on-other-devices). Then, now and
after every change:

```sh
docker compose up --build --wait
```

Open `https://hq-test.example.com`, with your domain. That is its only address, on the
server computer too.

**If you have been using `127.0.0.1:8000`,** it stops working with this update. First, open
it in each browser you used, wait for "Up to date.", and sign out of that device. Then
update, sign in at the HTTPS address, and turn notifications on there.

### Accounts

Create an account for each person, once the app is running:

```sh
docker compose exec server java -jar app.jar account
```

It asks for a name and a password of at least 12 characters. Run it again with the same
name to replace a forgotten password, which also signs out all of that person's devices.

Devices stay signed in. **If one is lost or stolen,** open the app on any other device,
press "Signed in as", and sign the lost one out using your own password. If the app
refuses, or you forgot your password, do one of these instead:

- Run the account command above with the name of the lost device's owner. It signs out
  **all** of that person's devices, and they sign in again with the new password.
- Remove the lost device from your Tailscale network, so it can no longer reach the app.

See [decision 0005](docs/decisions/0005-accounts-and-privacy.md) for what signing out does.

To try notifications, open Reminders, press Turn on, then add a reminder for 1 minute.

The Theme menu at the top changes how the app looks on that device.

## Find subscriptions in email

Optional. In Subscriptions, "Scan now" has an AI look for subscriptions, and you can
choose a day and time for it to happen by itself. What it finds is private until you share
it. [How it works](docs/decisions/0006-finding-subscriptions.md).

**To try it,** use the [preview copy](#preview-copy). It reads made-up emails, and a stand-in
answers instead of the AI, so it needs none of the setup below.

**The AI** needs an [Anthropic API key](https://platform.claude.com/settings/keys), which
is billed by use. Add it to `.env`:

```sh
AI_API_KEY=your-key
```

`AI_MODEL` chooses another Claude model, such as `claude-haiku-5-5`, which costs less.

**Gmail** has to be connected before the real app can scan anything. This is an early
prototype, so connect only a test account:

1. Signed in to [Google Cloud](https://console.cloud.google.com) as the test account,
   create a project and turn on the Gmail API.
2. Set up the project's sign-in for
   [personal use](https://support.google.com/cloud/answer/15549945). It then works only for
   that account. The "Testing" setting also works, but stops after 7 days.
3. Create an OAuth client of type "Web application". Add the redirect address of each copy
   you will connect from, exactly as shown but with your domain:
   - Real app: `https://hq-test.example.com/gmail-connected`
   - Preview copy: `http://localhost:8003/gmail-connected`
4. Add these to `.env`, using `openssl rand -hex 32` to make the last one:

   ```sh
   GOOGLE_CLIENT_ID=from-google
   GOOGLE_CLIENT_SECRET=from-google
   GOOGLE_TOKEN_KEY=64-random-hex-digits
   ```

Start the app again after changing `.env`, then open Subscriptions and press
Connect Gmail. The app works out its redirect address from `APP_DOMAIN`, so there is nothing else to set.

Scans pause while you are signed out on every device. Replacing your password does not
disconnect Gmail. Press Disconnect for that.

## Everyday commands

| To | Run |
|---|---|
| Stop the app and keep its data | `docker compose down` |
| See what it is doing | `docker compose logs -f` |
| **Erase all the real data** | `docker compose -p family-hq down -v` |

The database keeps the password it was first created with. If you lose or change
`.env`, the server can no longer sign in to it.

## Preview copy

A second copy for trying changes, with its own database and accounts. It can run beside
the real app, and only this computer can reach it. Start it from any branch's folder, once
that folder has a `.env` from the [first step](#run-the-whole-app):

```sh
docker compose -f compose.yaml -f compose.preview.yaml up --build --wait
```

Open <http://localhost:8003>, but not in Safari, which does not stay signed in there.
Starting it from another folder switches it to that branch and keeps its data. If that
branch is older than the data, erase the data first.

| To | Run |
|---|---|
| Create an account | `docker exec -it family-hq-preview-server-1 java -jar app.jar account` |
| Stop it and keep its data | `docker compose -p family-hq-preview down` |
| **Erase only the preview data** | `docker compose -p family-hq-preview down -v` |

The preview copy never uses the AI key or Google project in `.env`, unless you add
`compose.preview.real.yaml`. The AI is then billed, and Connect Gmail appears:

```sh
docker compose -f compose.yaml -f compose.preview.yaml -f compose.preview.real.yaml up --build --wait
```

Run the first command again to go back to the stand-ins.

**Always include `-p` with `down -v`.** Without it, the command erases the real app's data.

## Use it on other devices

The app opens only over HTTPS, and every device needs
[Tailscale](https://tailscale.com/download), signed in to the same network. Each person
also signs in to the app itself.

1. At Cloudflare, add a DNS record for your domain: type `A`, name `hq-test`, the
   server computer's Tailscale address (`tailscale ip -4`), and DNS only.
2. Create a Cloudflare API token from the "Edit zone DNS" template, for that domain only.
3. Add these to `.env`, which Git ignores:

   ```sh
   COMPOSE_PROFILES=https
   APP_DOMAIN=example.com
   CLOUDFLARE_API_TOKEN=...
   TAILSCALE_ADDRESS=100.x.y.z
   ```

4. On a Mac, in Docker Desktop, turn on Settings > Advanced > Allow privileged port
   forwarding to external machines. Without it, macOS refuses the standard HTTPS port.
5. Run `docker compose up --build --wait` again. The first certificate can take a few
   minutes.

Open `https://hq-test.example.com`, with your domain, on any of the devices. If it does
not start, see `docker compose logs https`. Tailscale must be running first.

## License

[MIT](LICENSE)
