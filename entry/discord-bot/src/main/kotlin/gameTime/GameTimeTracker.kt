package com.lurkerbot.gameTime

import com.lurkerbot.core.gameTime.TimeRecord
import com.lurkerbot.core.gameTime.TimerService
import com.lurkerbot.discordUser.UserTracker
import dev.kord.core.event.gateway.ReadyEvent
import dev.kord.core.event.user.PresenceUpdateEvent
import java.time.LocalDateTime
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

    fun processEvent(event: PresenceUpdateEvent, arrivedAt: LocalDateTime = LocalDateTime.now()) {
        val userId = event.user.id.toString()

        // Leaves out bots too, because they can't run the command to opt in. Don't look up the user
        // to check: that can take a request to Discord, which holds up everyone else's updates.
        if (!userTracker.userIsBeingTracked(userId)) {
            return
        }

        timerService.changeActivity(
            userId = userId,
            guildId = event.guildId.value.toString(),
            previous = event.old?.activities?.firstGame(),
            current = event.presence.activities.firstGame(),
            at = arrivedAt,
        )
    }
}
