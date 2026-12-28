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
import com.lurkerbot.mongodb.gameTime.createGameTimeIndexes
import com.mongodb.kotlin.client.MongoClient
import io.github.oshai.kotlinlogging.KotlinLoggingConfiguration

class PlydDependencies(connectionString: String = System.getenv("LURKER_BOT_DB")) {
    init {
        // Stops kotlin-logging from printing a line of its own that isn't in the logs' format. The
        // repositories below create the web app's first loggers. The bot creates one earlier, so it
        // also sets this itself.
        KotlinLoggingConfiguration.logStartupMessage = false
    }

    private val mongoClient = MongoClient.create(connectionString)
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

    /**
     * Changes a database made by an older version into what this version expects. Has to be safe to
     * run again, and while the version before is still running.
     */
    fun migrateDatabase() = createGameTimeIndexes(mongoClient)
}
