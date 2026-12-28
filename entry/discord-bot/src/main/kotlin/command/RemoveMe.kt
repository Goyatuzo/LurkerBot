package com.lurkerbot.command

import com.lurkerbot.core.currentlyPlaying.CurrentlyPlayingService
import com.lurkerbot.discordUser.UserTracker
import com.lurkerbot.discordUser.toUserInDiscord
import dev.kord.core.behavior.interaction.respondEphemeral
import dev.kord.core.entity.interaction.ApplicationCommandInteraction
import io.github.oshai.kotlinlogging.KotlinLogging

class RemoveMe(
    private val userTracker: UserTracker,
    private val currentlyPlayingService: CurrentlyPlayingService,
) : BotCommand {
    private val logger = KotlinLogging.logger {}

    override val name: String = "remove-me"
    override val description: String =
        "Stop tracking future game sessions. Will not delete game sessions in the past."

    override suspend fun invoke(interaction: ApplicationCommandInteraction) {
        val user = interaction.user.asUserOrNull()
        userTracker.removeUser(user.toUserInDiscord())
        // New presence events are ignored from here on, so nothing else would close the session.
        currentlyPlayingService.removeByUserId(user.id.toString())

        interaction.respondEphemeral {
            content =
                "Future game sessions will not be recorded. Existing records can be deleted with a separate command."
        }

        logger.info {
            "${interaction.invokedCommandName} was run for ${user.tag}"
        }
    }
}
