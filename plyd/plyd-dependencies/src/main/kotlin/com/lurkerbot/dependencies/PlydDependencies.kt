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
import com.mongodb.kotlin.client.MongoClient

class PlydDependencies(connectionString: String = System.getenv("LURKER_BOT_DB")) {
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
}
