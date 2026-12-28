package com.lurkerbot

import com.lurkerbot.dependencies.PlydDependencies
import io.github.oshai.kotlinlogging.KotlinLogging
import io.github.oshai.kotlinlogging.KotlinLoggingConfiguration
import kotlin.system.exitProcess

/**
 * Brings the database up to date and exits, without connecting to Discord. The running bot can keep
 * recording meanwhile.
 *
 * It has a main class of its own instead of being an argument of the bot's. Versions of the bot
 * from before this existed ignore arguments, and would start a second bot.
 */
fun main() {
    KotlinLoggingConfiguration.logStartupMessage = false
    val logger = KotlinLogging.logger {}

    try {
        logger.info { "Migrating the database" }
        PlydDependencies().migrateDatabase()
        logger.info { "The database is up to date" }
    } catch (ex: Throwable) {
        logger.error(ex) { "The migration failed" }
        exitProcess(1)
    }
    exitProcess(0)
}
