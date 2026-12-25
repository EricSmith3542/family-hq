# Server

Spring Boot application. Needs Java 25. Gradle is included.

If Java came from Homebrew, point Gradle at it first:

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
```

```sh
./gradlew test      # run the tests
./gradlew bootRun   # start on http://127.0.0.1:8080, Ctrl+C to stop
```

Check that it is running: <http://127.0.0.1:8080/actuator/health>
