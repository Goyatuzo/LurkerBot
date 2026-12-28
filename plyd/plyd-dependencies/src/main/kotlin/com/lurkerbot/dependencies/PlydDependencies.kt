package com.lurkerbot.dependencies

import com.lurkerbot.core.currentlyPlaying.CurrentlyPlayingRepository
import com.lurkerbot.core.currentlyPlaying.CurrentlyPlayingService
import com.lurkerbot.core.discordUser.DiscordUserRepository
import com.lurkerbot.core.discordUser.UserService
import com.lurkerbot.core.gameTime.GameTimeService
import com.lurkerbot.core.gameTime.TimeSummaryService
import com.lurkerbot.core.gameTime.TimerRepository
import com.lurkerbot.core.page.PageService
import com.lurkerbot.mongodb.currentlyPlaying.MongoCurrentlyPlayingRepository
import com.lurkerbot.mongodb.discordUser.MongoDiscordUserRepository
import com.lurkerbot.mongodb.gameTime.MongoTimerRepository
import com.mongodb.ConnectionString
import com.mongodb.MongoClientSettings
import com.mongodb.kotlin.client.MongoClient
import io.github.oshai.kotlinlogging.KotlinLoggingConfiguration
import java.util.concurrent.TimeUnit

class PlydDependencies(connectionString: String = System.getenv("LURKER_BOT_DB")) {
    init {
        // Stops kotlin-logging from printing a line of its own that isn't in the logs' format. The
        // repositories below create the web app's first loggers. The bot creates one earlier, so it
        // also sets this itself.
        KotlinLoggingConfiguration.logStartupMessage = false
    }

    // The driver waits forever for an answer unless told otherwise, and the bot handles one event
    // at
    // a time. A socketTimeoutMS in the connection string takes precedence.
    private val mongoClient =
        MongoClient.create(
            MongoClientSettings.builder()
                .applyToSocketSettings { it.readTimeout(30, TimeUnit.SECONDS) }
                .applyConnectionString(ConnectionString(connectionString))
                .build(),
        )
    val timerRepository: TimerRepository = MongoTimerRepository(mongoClient)
    val userRepository: DiscordUserRepository = MongoDiscordUserRepository(mongoClient)
    val currentlyPlayingRepository: CurrentlyPlayingRepository =
        MongoCurrentlyPlayingRepository(mongoClient)

    val gameTimerService = GameTimeService(timerRepository)
    val currentlyPlayingService = CurrentlyPlayingService(currentlyPlayingRepository)
    val userService = UserService(userRepository)
    val timeSummaryService = TimeSummaryService(timerRepository)

    val pageService =
        PageService(
            userService = userService,
            gameTimeService = gameTimerService,
            timerRepository = timerRepository,
            timeSummaryService = timeSummaryService,
            currentlyPlayingService = currentlyPlayingService,
        )
}
