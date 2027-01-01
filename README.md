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

Subscriptions shows costs in US dollars. For another currency, add its code to `.env`, such
as `CURRENCY=EUR`, and start the app again. This does not convert costs already entered.

### Meals

Meals keeps track of the food at home and your recipes. Reading a photo of a receipt and
suggesting recipes use Claude, which needs an Anthropic API key and is **billed by use**.
To turn them on, create a key in the [Claude Console](https://platform.claude.com/), add it
to `.env` as `ANTHROPIC_API_KEY=...`, and start the app again. Everything else in Meals
works without one.

Anthropic receives the receipt photo, including anything else printed on it, or the names of
the food in stock. Each person can make 30 such requests in 24 hours. See
[decision 0008](docs/decisions/0008-meals.md).

### Feature requests

Requests sends an idea to a bot, which plans it, may ask questions, builds it and opens a pull
request on GitHub. It never merges anything. To turn it on:

1. Set up the bot, as its [README](.github/feature-bot/README.md#set-up) explains.
2. On GitHub, open Settings > Developer settings > Personal access tokens > Fine-grained
   tokens. Create one for **only** this repository, with **Actions: Read and write** and nothing
   else.
3. Add it to `.env` as `GITHUB_ACCESS_TOKEN=...`, and start the app again. If your copy of
   this repository has another address, also add `FEATURE_REQUESTS_REPOSITORY=owner/name`.

**What the bot writes is public**, and anyone signed in to the app can start it. See
[decision 0007](docs/decisions/0007-feature-requests.md).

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
