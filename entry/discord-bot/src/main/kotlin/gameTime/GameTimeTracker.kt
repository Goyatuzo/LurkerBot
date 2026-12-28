package com.lurkerbot.gameTime

import com.lurkerbot.core.gameTime.TimeRecord
import com.lurkerbot.core.gameTime.TimerService
import com.lurkerbot.discordUser.UserTracker
import dev.kord.core.event.gateway.ReadyEvent
import dev.kord.core.event.user.PresenceUpdateEvent
import kotlinx.coroutines.flow.collectIndexed

/** Passes what Discord reports about tracked users on to [TimerService], in the domain's terms. */
class GameTimeTracker(
    private val timerService: TimerService,
    private val userTracker: UserTracker,
) {

    suspend fun initialize(readyEvent: ReadyEvent) {
        val guilds = readyEvent.getGuilds()

        guilds.collectIndexed { _, guild ->
            guild.members.collectIndexed { _, member ->
                val userId = member.id.toString()

                if (userTracker.userIsBeingTracked(userId)) {
                    val game = member.getPresenceOrNull()?.activities?.firstGame()

                    if (game != null) {
                        timerService.beginLogging(
                            userId,
                            guild.id.toString(),
                            TimeRecord.begin(userId, game),
                        )
                    }
                }
            }
        }
    }

    suspend fun processEvent(event: PresenceUpdateEvent) {
        val userId = event.user.id.toString()

        // In this order, because Kord may have to ask Discord for a user it doesn't know
        if (!userTracker.userIsBeingTracked(userId) || event.getUser().isBot) {
            return
        }

        timerService.changeActivity(
            userId = userId,
            guildId = event.guildId.value.toString(),
            previous = event.old?.activities?.firstGame(),
            current = event.presence.activities.firstGame(),
        )
    }
}
