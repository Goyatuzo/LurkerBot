package com.lurkerbot

import com.lurkerbot.command.RegisterCommands
import com.lurkerbot.core.gameTime.TimerService
import com.lurkerbot.dependencies.PlydDependencies
import com.lurkerbot.discordUser.UserTracker
import com.lurkerbot.gameTime.GameTimeTracker
import dev.kord.core.Kord
import dev.kord.core.event.gateway.ReadyEvent
import dev.kord.core.event.user.PresenceUpdateEvent
import dev.kord.core.on
import dev.kord.gateway.Intent
import dev.kord.gateway.Intents
import dev.kord.gateway.PrivilegedIntent
import io.github.oshai.kotlinlogging.KotlinLogging
import io.github.oshai.kotlinlogging.KotlinLoggingConfiguration
import java.time.ZoneId

private val logger = run {
    // Stops kotlin-logging from printing a line of its own that isn't in the logs' format. It has
    // to be set before the first logger is created.
    KotlinLoggingConfiguration.logStartupMessage = false
    KotlinLogging.logger {}
}

suspend fun main() {
    // Session times are stored in this zone, and are only correct when it is UTC.
    logger.info { "Starting the bot. Time zone: ${ZoneId.systemDefault()}" }

    val client = Kord(System.getenv("LURKER_BOT_TOKEN"))

    val dependencies = PlydDependencies()

    val gameTimer = TimerService(dependencies.timerRepository, dependencies.currentlyPlayingService)
    val userTracker = UserTracker(dependencies.userRepository)
    val gameTimeTracker = GameTimeTracker(gameTimer, userTracker)

    dependencies.currentlyPlayingService.clearAll()

    RegisterCommands(client, userTracker, dependencies.currentlyPlayingService).initialize()

    client.on<PresenceUpdateEvent> { gameTimeTracker.processEvent(this) }

    client.on<ReadyEvent> {
        userTracker.initialize()
        gameTimeTracker.initialize(readyEvent = this)
    }

    @OptIn(PrivilegedIntent::class)
    client.login { intents = Intents.nonPrivileged + Intent.GuildPresences }
}
