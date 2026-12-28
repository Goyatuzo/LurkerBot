import org.gradle.api.tasks.testing.logging.TestExceptionFormat

plugins {
    alias(libs.plugins.kotlin)
}

repositories {
    mavenCentral()
}

// Runs the whole bot, and follows a session from the bot to the web app. Kept apart from `test`
// because it needs Docker.
val integrationTest: SourceSet = sourceSets.create("integrationTest") {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}

configurations[integrationTest.implementationConfigurationName]
    .extendsFrom(configurations.implementation.get())
configurations[integrationTest.runtimeOnlyConfigurationName]
    .extendsFrom(configurations.runtimeOnly.get())

tasks.register<Test>("integrationTest") {
    description = "Runs the bot and web app against a real MongoDB and a fake Discord. Needs Docker."
    group = "verification"
    testClassesDirs = integrationTest.output.classesDirs
    classpath = integrationTest.runtimeClasspath
    // Otherwise the console doesn't say that Docker is missing.
    testLogging.exceptionFormat = TestExceptionFormat.FULL
    // Nothing listens there, so a mistake in these tests can't connect the bot to the real Discord.
    systemProperty("https.proxyHost", "127.0.0.1")
    systemProperty("https.proxyPort", "1")
}

// Lets `build` catch compile errors in these tests without needing Docker.
tasks.check { dependsOn(integrationTest.classesTaskName) }

dependencies {
    implementation(project(":plyd:plyd-dependencies"))
    implementation(project(":plyd:plyd-core"))
    implementation(libs.kord.core)
    implementation(libs.kotlinLogging)

    testImplementation(libs.bundles.googleTruth)
    // MockK would raise coroutines above the version the bot runs with.
    testImplementation(libs.mockK) { exclude(group = "org.jetbrains.kotlinx") }

    "integrationTestImplementation"(project(":entry:web"))
    "integrationTestImplementation"(testFixtures(project(":plyd:plyd-mongodb")))
    "integrationTestImplementation"(libs.ktor.server.jvm.testHost)
    "integrationTestImplementation"(libs.ktor.server.jvm.netty)
    "integrationTestImplementation"(libs.ktor.server.jvm.websockets)
    "integrationTestImplementation"(libs.mockK)
}

tasks.register<JavaExec>("run") {
    description = "Runs the bot on the JDK the build uses."
    group = "application"
    mainClass = "com.lurkerbot.LurkerBotKt"
    classpath = sourceSets.main.get().runtimeClasspath
}

tasks.register<JavaExec>("migrate") {
    description = "Brings the database up to date, without starting the bot."
    group = "application"
    mainClass = "com.lurkerbot.MigrateKt"
    classpath = sourceSets.main.get().runtimeClasspath
}

tasks.register<Jar>("fatJar") {
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    archiveBaseName = "lurkerbot-bot-fat"
    manifest {
        attributes["Main-Class"] = "com.lurkerbot.LurkerBotKt"
    }
    dependsOn(configurations.runtimeClasspath)
    from({ configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) } })
    with(tasks.jar.get() as CopySpec)
}
