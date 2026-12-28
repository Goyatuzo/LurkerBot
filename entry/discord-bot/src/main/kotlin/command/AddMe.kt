package com.lurkerbot.command

import com.lurkerbot.core.currentlyPlaying.CurrentlyPlayingService
import com.lurkerbot.discordUser.UserTracker
import com.lurkerbot.discordUser.toUserInDiscord
import dev.kord.core.behavior.interaction.respondEphemeral
import dev.kord.core.entity.interaction.ApplicationCommandInteraction
import io.github.oshai.kotlinlogging.KotlinLogging

class AddMe(
    private val userTracker: UserTracker,
    private val currentlyPlayingService: CurrentlyPlayingService,
) : BotCommand {
    private val logger = KotlinLogging.logger {}

    override val name: String = "add-me"
    override val description: String =
        "Start tracking the time you play games. If you're already tracking, update your username."

    override suspend fun invoke(interaction: ApplicationCommandInteraction) {
        val user = interaction.user.asUserOrNull()
        if (!userTracker.userIsBeingTracked(user.id.toString())) {
            // A presence event handled during /remove-me can leave a session behind. It has to go
            // before tracking starts, or it would be saved with the opted-out time included.
            currentlyPlayingService.removeByUserId(user.id.toString())
        }
        userTracker.addUser(user.toUserInDiscord())

        interaction.respondEphemeral {
            content = "You are now tracked as **${user.tag}**"
        }

        logger.info {
            "${interaction.invokedCommandName} was run for ${user.tag}"
        }
    }
}
