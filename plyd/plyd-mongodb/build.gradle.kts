import org.gradle.api.tasks.testing.logging.TestExceptionFormat

plugins {
    alias(libs.plugins.kotlin)
}

repositories {
    mavenCentral()
}

// Kept apart from `test` because these need Docker.
val integrationTest: SourceSet by sourceSets.creating {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}

configurations[integrationTest.implementationConfigurationName]
    .extendsFrom(configurations.implementation.get())
configurations[integrationTest.runtimeOnlyConfigurationName]
    .extendsFrom(configurations.runtimeOnly.get())

tasks.register<Test>("integrationTest") {
    description = "Runs the repositories against a real MongoDB. Needs Docker."
    group = "verification"
    testClassesDirs = integrationTest.output.classesDirs
    classpath = integrationTest.runtimeClasspath
    // Otherwise the console doesn't say that Docker is missing.
    testLogging.exceptionFormat = TestExceptionFormat.FULL
}

// Lets `build` catch compile errors in these tests without needing Docker.
tasks.check { dependsOn(integrationTest.classesTaskName) }

dependencies {
    implementation(project(":plyd:plyd-core"))
    implementation(libs.kmongo)
    implementation(libs.kotlinLogging)
    implementation(libs.kotlinx.dateTime)

    "integrationTestImplementation"(libs.testcontainers.mongodb)
    "integrationTestImplementation"(libs.googleTruth)
}
