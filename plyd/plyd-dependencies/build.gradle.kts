plugins {
    alias(libs.plugins.kotlin)
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(project(":plyd:plyd-core"))
    implementation(project(":plyd:plyd-mongodb"))
    implementation(libs.mongodb.driver)
    implementation(libs.kotlinLogging)

    // Writes both apps' logs. Without a backend SLF4J discards them. Configured by logback.xml here.
    runtimeOnly(libs.logback)
}