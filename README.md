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

Open <http://127.0.0.1:8000>. Only this computer can reach it.

There is no real sign-in yet. You are Alex, a made-up person. Open
<http://127.0.0.1:8000/?as=sam> in a second window to be Sam, and tick "Pretend to be
offline" to see what happens when two people change the same thing.

## Find subscriptions in email

Optional. Under Subscriptions, "Scan now" has an AI look for subscriptions, and you can
choose a day and time for it to happen by itself. Without a Gmail account connected, it
reads made-up emails. [How it works](docs/decisions/0005-finding-subscriptions.md).

**The AI** needs an [Anthropic API key](https://platform.claude.com/settings/keys), which
is billed by use. Add it to `.env`:

```sh
AI_API_KEY=your-key
```

`AI_MODEL` chooses another Claude model, such as `claude-haiku-5-5`, which costs less.

**Gmail** is not needed to try it. There is no real sign-in yet, so connect only a test
account:

1. Signed in to [Google Cloud](https://console.cloud.google.com) as the test account,
   create a project and turn on the Gmail API.
2. Set up the project's sign-in for
   [personal use](https://support.google.com/cloud/answer/15549945). It then works only for
   that account. The "Testing" setting also works, but stops after 7 days.
3. Create an OAuth client of type "Web application", with this redirect address:
   `http://127.0.0.1:8000/gmail-connected`
4. Add these to `.env`, using `openssl rand -hex 32` to make the last one:

   ```sh
   GOOGLE_CLIENT_ID=from-google
   GOOGLE_CLIENT_SECRET=from-google
   GOOGLE_TOKEN_KEY=64-random-hex-digits
   ```

Start the app again after changing `.env`, then press Connect Gmail.

## Everyday commands

| To | Run |
|---|---|
| Stop the app and keep its data | `docker compose down` |
| See what it is doing | `docker compose logs -f` |
| **Erase all its data** | `docker compose down -v` |

The database keeps the password it was first created with. If you lose or change
`.env`, the server can no longer sign in to it.

This is separate from the development setup, and has its own database.

## License

[MIT](LICENSE)
