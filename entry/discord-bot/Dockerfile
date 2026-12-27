# Builds the image for the Discord bot. Run it from the top of the repository, which it needs as its context:
# docker build -f entry/discord-bot/Dockerfile .

# Keep the Java version in step with gradle/libs.versions.toml, here and in the second stage. The
# digests pin the exact images. Dependabot proposes new ones, which is how Java's security fixes get in.
FROM eclipse-temurin:25-jdk-noble@sha256:4b8048a40721206a8880e8cd3a6a699fb3d94be4afb5c8ff587bbd8b303149a1 AS build
WORKDIR /src

# Fail if this image's JDK is not the version the build asks for, instead of downloading another.
# It has to be a properties file: Gradle ignores this setting when it is passed with -D.
RUN mkdir -p /root/.gradle \
    && printf '%s\n' \
        'org.gradle.java.installations.auto-download=false' \
        'org.gradle.daemon=false' \
        > /root/.gradle/gradle.properties

# Gradle itself
COPY gradlew ./
COPY gradle/wrapper gradle/wrapper
RUN ./gradlew --version

# Dependencies. This layer is reused until a build file changes. Gradle only downloads the compiler
# when there is something to compile, hence the temporary source file in each module. The other app
# isn't built, but Gradle needs its directory to exist.
COPY settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle/libs.versions.toml gradle/
COPY plyd/plyd-core/build.gradle.kts plyd/plyd-core/
COPY plyd/plyd-mongodb/build.gradle.kts plyd/plyd-mongodb/
COPY plyd/plyd-dependencies/build.gradle.kts plyd/plyd-dependencies/
COPY entry/discord-bot/build.gradle.kts entry/discord-bot/
RUN mkdir -p entry/web \
    && for module in plyd/* entry/discord-bot; do \
        mkdir -p "$module/src/main/kotlin" \
        && echo 'private const val PLACEHOLDER = 0' > "$module/src/main/kotlin/Placeholder.kt" \
        || exit 1; \
    done \
    && ./gradlew :entry:discord-bot:fatJar \
    && rm -rf .gradle .kotlin build plyd/*/src plyd/*/build entry/discord-bot/src entry/discord-bot/build

COPY plyd plyd
COPY entry/discord-bot entry/discord-bot
RUN ./gradlew :entry:discord-bot:fatJar

FROM eclipse-temurin:25-jre-noble@sha256:e1f573688f5faf6da5726c0edc3a52bfd8b160f512532ba3aa5a37a79d5c9ffb
RUN useradd --uid 10001 --no-create-home --shell /usr/sbin/nologin lurkerbot
WORKDIR /app
# The app stores and compares times in the JVM's time zone, so it must be UTC. The entrypoint also
# sets it, in case the container is started with another TZ.
ENV TZ=UTC
USER lurkerbot
COPY --from=build /src/entry/discord-bot/build/libs/lurkerbot-bot-fat.jar lurkerbot-bot.jar
ENTRYPOINT ["java", "-Duser.timezone=UTC", "-jar", "lurkerbot-bot.jar"]

# Last, because the revision changes with every commit. `source` links the package to the repository
# on GitHub. `version` replaces the one of the base image, which is Ubuntu's.
ARG REVISION=unknown
LABEL org.opencontainers.image.source="https://github.com/Goyatuzo/LurkerBot" \
      org.opencontainers.image.description="Discord bot that records how long people play each game" \
      org.opencontainers.image.revision="$REVISION" \
      org.opencontainers.image.version="$REVISION"
