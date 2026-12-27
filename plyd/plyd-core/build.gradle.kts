plugins {
    alias(libs.plugins.kotlin)
    alias(libs.plugins.kotlin.serialization)
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(libs.kotlinx.dateTime)
    implementation(libs.kotlinx.serialization.json)
    api(libs.michaelBullResult)
    implementation(libs.kotlinLogging)
    // kotlin-logging needs it but doesn't bring it.
    runtimeOnly(libs.slf4j.api)

    // MockK would raise coroutines above the version the apps run with.
    testImplementation(libs.mockK) { exclude(group = "org.jetbrains.kotlinx") }
    testImplementation(libs.bundles.googleTruth)
}