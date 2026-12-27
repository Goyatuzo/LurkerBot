plugins {
    // Downloads the JDK the build asks for when it isn't installed.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "LurkerBot"
include(":plyd:plyd-core", ":plyd:plyd-mongodb", ":plyd:plyd-dependencies", ":entry:discord-bot", ":entry:web")
