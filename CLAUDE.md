# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Overview

LurkerBot is a Discord bot (Kotlin, Kord) that listens to presence updates and records how long opted-in users play each game in MongoDB. Users opt in and out with the `/add-me` and `/remove-me` slash commands.

The sibling project [LurkerSite](https://github.com/Goyatuzo/LurkerSite) (usually checked out at `../LurkerSite`) is a Flask app that reads the same database and shows the data to users. See [Shared database](#shared-database) before changing anything that is persisted.

## Commands

The build uses JDK 25 (`jdk` in `gradle/libs.versions.toml`), which Gradle downloads if needed. Gradle itself needs JDK 17 or later to start. When changing the version, also change CI and both Dockerfiles.

```sh
./gradlew build            # Compile, spotlessCheck and unit tests. CI runs this and integrationTest on every PR and before publishing
./gradlew spotlessApply    # Fix formatting (ktfmt, kotlinlang style); build fails on violations

# Tests for one module, class or method
./gradlew :plyd:plyd-core:test
./gradlew :plyd:plyd-core:test --tests "com.lurkerbot.core.gameTime.TimerServiceTest"
./gradlew :entry:discord-bot:test --tests "*GameTimeTrackerTest.A bot doesn't call anything"

# Integration tests: run the MongoDB code against a real database. Needs Docker; not part of `build`
./gradlew integrationTest

# Run the bot
./gradlew :entry:discord-bot:run

# Build it as a single jar, which needs Java 25 or later to run
./gradlew :entry:discord-bot:fatJar
java -jar entry/discord-bot/build/libs/lurkerbot-bot-fat.jar

# Run the web app on port 8080 (override with PORT); -Pdevelopment turns on Ktor development mode
./gradlew :entry:web:run -Pdevelopment

docker compose up -d mongodb   # Local MongoDB on 27017 (user / password)
docker compose up --build      # MongoDB, the bot and the web app. Needs a .env file; see README.md
```

Environment variables:

- `LURKER_BOT_DB`: MongoDB connection string, required by both the bot and the web app. For the compose database: `mongodb://user:password@localhost:27017`.
- `LURKER_BOT_TOKEN`: Discord bot token. The bot needs the privileged Presence intent.
- `env`: when set to `PRODUCTION`, slash commands are registered globally. Otherwise they are registered per guild. Either way, startup first deletes all of the application's existing global and guild commands, so don't run a dev build with the production token.

## Architecture

Gradle multi-module project; dependency versions live in `gradle/libs.versions.toml`.

- `plyd/plyd-core`: domain models, services and repository **interfaces**. It knows nothing about Discord or MongoDB.
- `plyd/plyd-mongodb`: implementations of those interfaces with the official MongoDB Kotlin driver. Each repository file maps its models to and from BSON documents by hand.
- `plyd/plyd-dependencies`: `PlydDependencies`, the hand-written wiring that builds the Mongo client, repositories and services. Register new services here. It also brings in Logback and `logback.xml`, the logging setup of both apps.
- `entry/discord-bot`: Kord event handlers and slash commands. New commands implement `BotCommand` and are added to the list in `RegisterCommands`.
- `entry/web`: Ktor and Pebble app with JSON endpoints and server-rendered user pages. It overlaps with LurkerSite but is separate from it.

Services report expected failures as `Result<T, DomainError>` from `com.michael-bull.kotlin-result` (not `kotlin.Result`), with the error types in `core/error/ServiceError.kt`.

### How a session is recorded

1. `runBot` handles `ReadyEvent` and `PresenceUpdateEvent` one at a time, in the order they arrive (`handleInOrder`). Don't use Kord's `on` for them: it runs handlers side by side, and overlapping updates save the same time twice. A slow handler holds up all later events, so don't make requests to Discord in it. Times are taken when an update arrives, not when it's handled. `GameTimeTracker` (discord-bot) receives a `PresenceUpdateEvent`, ignores untracked users, and picks the first activity of type `Game`. It converts what Kord reports to a `GameActivity` and passes the old and new one to `TimerService.changeActivity`. Kord's types stay in `discord-bot`; the rules below are in `plyd-core`.
2. If the game stopped, or its name, details, state or asset text changed, `changeActivity` calls `endLogging`. If a game is active, it then calls `beginLogging`. One sitting therefore produces many `game_time` records, one per distinct presence state.
3. `beginLogging` stores the open session in `currently_playing`. `endLogging` removes it and inserts a finished `TimeRecord` into `game_time`, dropping sessions shorter than 5 seconds.

Things that depend on this flow:

- Discord sends one presence event per guild shared with the user. `currently_playing` holds one entry per user, tagged with the guild that opened it. Events from other guilds return `GameIsAlreadyLogging` or `LoggingInDifferentServer`, which is expected and prevents double counting.
- The bot drops `currently_playing` at startup and rebuilds it from live presences on `ReadyEvent`, so sessions open during a restart lose their earlier time.
- `/remove-me` discards the user's open session, and `/add-me` discards any left over from before the user opted in. `/add-me` doesn't open a session: a game already in progress is recorded from the next presence update.
- `UserTracker` caches tracked and untracked users in memory. Editing `discord_db_user` directly may not take effect until the bot restarts.

### Shared database

Both projects use the `lurker-bot` database. LurkerBot is the only writer; LurkerSite has no shared schema or types and queries these fields by name in raw aggregation pipelines.

| Collection | Model | Read by LurkerSite |
| --- | --- | --- |
| `game_time` | `TimeRecord` | yes |
| `discord_db_user` | `UserInDiscord` | yes |
| `currently_playing` | `CurrentlyPlaying` | no |

- The stored field names are strings in the `plyd-mongodb` repository files, in both the mapping functions and the queries. They match the Kotlin property names, but renaming a property doesn't rename the field. Changing a field name breaks LurkerSite and orphans existing documents, so make matching changes in both repositories.
- Null properties are stored as nulls, not left out. Older documents may lack a nullable field, or have fields the models don't, such as `gameType`.
- Timestamps are `LocalDateTime.now()`, and the driver stores that wall-clock value as if it were UTC, to the millisecond. LurkerSite also treats it as UTC, so the bot has to run with its time zone set to UTC for times to be correct.

## Testing

Tests use JUnit 4 (`org.junit.Test`, which arrives transitively through Truth), MockK and Truth. `useJUnitPlatform()` is not configured, so write new tests with JUnit 4 annotations.

Two modules have an `integrationTest` source set, which uses Testcontainers to run against the same MongoDB version as `docker-compose.yml`. Change the two versions together. CI runs them on every PR and before publishing.

- `plyd-mongodb`: the repositories, and `LurkerSiteContractTest`, which pins the stored documents LurkerSite reads.
- `discord-bot`:
  - `SessionEndToEndTest` runs the bot's session code and the web app together, with mocks for Kord's events.
  - `DiscordEndToEndTest` runs the whole bot, with the real Kord, against `FakeDiscord`, a local HTTP and gateway server. What it sends was written from Discord's documentation, not recorded, so passing doesn't prove that the real Discord behaves the same. The tests have no way to reach the real Discord: the task sends every other HTTPS connection to a closed port.

The generated histories in `DiscordEndToEndTest` use new random seeds on every run, so a failure can be an older bug that has nothing to do with the change being tested. The message has the seed to repeat it with.

The two `discord-bot` tests share a classpath with the web app, so there Kord runs with the web app's newer Ktor and coroutines versions.

## Deployment

- Each app has its own `Dockerfile`, `entry/discord-bot/Dockerfile` and `entry/web/Dockerfile`, which builds only that app. Both use the top of the repository as their build context. The server runs `linux/amd64`.
- Dependabot (`.github/dependabot.yml`) opens weekly PRs for libraries, GitHub Actions and the Java base images, which the Dockerfiles pin by digest. Merging a base image update is what publishes images with Java's latest security fixes. The MongoDB image and major Java versions are updated by hand, because other places have to change with them.
- A new module needs its own `COPY` line for its build file in the Dockerfile of each app that uses it, and its directory has to exist in the other one. `.dockerignore` lists what may enter the build context, so a new top-level directory has to be added there too.
- Both images set the time zone to UTC (see [Shared database](#shared-database)). Each app logs its time zone at startup.
- Logs go to stdout at INFO, with times in UTC. What users play is only logged at DEBUG, so that `docker logs` doesn't become a second play history.
- `docker-compose.yml` is for local use, so it doesn't set `env`. Don't add `PRODUCTION` there.
- `main.yml` builds both images on every PR and smoke-tests them through Compose, without a real bot token.
- `publish.yml` runs on every push to `main` and on tags like `v1.2.3`. It calls `main.yml`, then pushes the same images it tested to `ghcr.io/goyatuzo/lurkerbot-bot` and `ghcr.io/goyatuzo/lurkerbot-web`: a push to `main` as the full commit SHA and `latest`, a tag as `1.2.3` only. `latest` only moves if the commit is still the newest on `main`.
- The images are built without a cache shared between runs. If one is added, it must not be one that pull requests can write to.
- `production/bot` and `production/web` each have a Compose file and `.env.example` for running that app's published image on a server. They are separate on purpose: each has its own project name, settings and `LURKERBOT_TAG`, and works without the other. Neither includes a database.
- The two apps can therefore run different versions against the same database. Keep changes to stored data readable by the version before.
- Only one bot may run per token. The fixed `container_name` prevents a second one on the same server, so don't remove it. Local Compose reads `LURKER_BOT_DEV_TOKEN` and production `LURKER_BOT_TOKEN`, so that neither picks up the other's.
