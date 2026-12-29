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

To try notifications, press Turn on under Reminders, then add a reminder for 1 minute.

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
