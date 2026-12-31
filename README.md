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

Then, now and after every change:

```sh
docker compose up --build --wait
```

Open <http://127.0.0.1:8000>. Only this computer can reach it, unless you
[add other devices](#use-it-on-other-devices).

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

In Safari on the server computer, use the [HTTPS address](#use-it-on-other-devices).
Safari does not stay signed in at `127.0.0.1`.

To try notifications, press Turn on under Reminders, then add a reminder for 1 minute.

| To | Run |
|---|---|
| Stop the app and keep its data | `docker compose down` |
| See what it is doing | `docker compose logs -f` |
| **Erase all its data** | `docker compose down -v` |

The database keeps the password it was first created with. If you lose or change
`.env`, the server can no longer sign in to it.

This is separate from the development setup, and has its own database.

## Use it on other devices

Phones need HTTPS, and every device needs [Tailscale](https://tailscale.com/download),
signed in to the same network. Each person also signs in to the app itself.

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
