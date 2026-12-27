import org.gradle.api.tasks.testing.logging.TestExceptionFormat

plugins {
    alias(libs.plugins.kotlin)
}

repositories {
    mavenCentral()
}

// Follows a session from a Discord event to the web app. Kept apart from `test` because it needs
// Docker.
val integrationTest: SourceSet by sourceSets.creating {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}

configurations[integrationTest.implementationConfigurationName]
    .extendsFrom(configurations.implementation.get())
configurations[integrationTest.runtimeOnlyConfigurationName]
    .extendsFrom(configurations.runtimeOnly.get())

tasks.register<Test>("integrationTest") {
    description = "Runs the bot and web app together against a real MongoDB. Needs Docker."
    group = "verification"
    testClassesDirs = integrationTest.output.classesDirs
    classpath = integrationTest.runtimeClasspath
    // Otherwise the console doesn't say that Docker is missing.
    testLogging.exceptionFormat = TestExceptionFormat.FULL
}

// Lets `build` catch compile errors in these tests without needing Docker.
tasks.check { dependsOn(integrationTest.classesTaskName) }

dependencies {
    implementation(project(":plyd:plyd-dependencies"))
    implementation(project(":plyd:plyd-core"))
    implementation("dev.kord:kord-core:0.8.0-M16")

    testImplementation(libs.googleTruth)
    testImplementation(libs.mockK)

    "integrationTestImplementation"(project(":entry:web"))
    "integrationTestImplementation"(testFixtures(project(":plyd:plyd-mongodb")))
    "integrationTestImplementation"(libs.ktor.server.jvm.tests)
    "integrationTestImplementation"(libs.mockK)
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    kotlinOptions.freeCompilerArgs += "-opt-in=kotlin.RequiresOptIn"
}

val fatJar = task("fatJar", type = Jar::class) {
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    archiveBaseName = "lurkerbot-bot-fat"
    manifest {
        attributes["Main-Class"] = "com.lurkerbot.LurkerBotKt"
    }
    from(configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) })
    with(tasks.jar.get() as CopySpec)
}
