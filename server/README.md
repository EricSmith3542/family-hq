# Server

Spring Boot application with a Postgres database. Needs Java 25 and Docker, with
Docker running. Gradle is included.

If Java came from Homebrew, point Gradle at it first:

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
```

```sh
./gradlew test      # run the tests
./gradlew bootRun   # start on http://127.0.0.1:8080, Ctrl+C to stop
```

`bootRun` also starts the development database, and stops it when the server
stops. Gradle's progress stays at 80% while the server runs, which is normal.

Check that it is running: <http://127.0.0.1:8080/actuator/health>. It reports
`DOWN` if the database cannot be reached.

## Database

- Changes to the database structure are numbered SQL files in
  `src/main/resources/db/migration`. They run when the server starts. Add a new
  file for each change, and never edit one that has been merged.
- Tests use their own temporary database, not the development one.
- To look inside the development database, connect to `127.0.0.1:54320` while the
  server is running. The name and sign-in are in `compose.yaml`.
- To erase the development data and start again, run
  `docker compose -p family-hq-dev down -v`.
