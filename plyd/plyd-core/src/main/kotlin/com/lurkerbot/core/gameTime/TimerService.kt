package com.lurkerbot.core.gameTime

import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import com.github.michaelbull.result.Result
import com.github.michaelbull.result.andThen
import com.lurkerbot.core.currentlyPlaying.CurrentlyPlaying
import com.lurkerbot.core.currentlyPlaying.CurrentlyPlayingService
import com.lurkerbot.core.error.*
import io.github.oshai.kotlinlogging.KotlinLogging
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

class TimerService(
    private val timerRepository: TimerRepository,
    private val currentlyPlayingService: CurrentlyPlayingService,
) {
    private val logger = KotlinLogging.logger {}

    /**
     * Ends the user's session if they stopped playing or their activity changed, and begins one if
     * they are playing. Either can be refused, for example because another guild opened the
     * session. That is expected, so it isn't reported.
     *
     * Has to be called for one change at a time, in the order they happened. Overlapping calls can
     * save the same session twice.
     */
    fun changeActivity(
        userId: String,
        guildId: String,
        previous: GameActivity?,
        current: GameActivity?,
        at: LocalDateTime = LocalDateTime.now(),
    ) {
        if (current == null || current != previous) {
            endLogging(userId, guildId, at)
        }

        if (current != null) {
            // Also when nothing changed, because a user who opted in while playing has no session
            beginLogging(userId, guildId, TimeRecord.begin(userId, current, at))
        }
    }

    fun beginLogging(
        userId: String,
        guildId: String,
        record: TimeRecord,
    ): Result<Unit, DomainError> =
        if (currentlyPlayingService.isUserCurrentlyPlayingById(userId)) {
            Err(GameIsAlreadyLogging(userId, record))
        } else {
            val toCurrentlyPlaying = CurrentlyPlaying.from(record, guildId)

            logger.debug { "Began recording $toCurrentlyPlaying" }

            currentlyPlayingService.save(toCurrentlyPlaying)
            Ok(Unit)
        }

    fun endLogging(
        userId: String,
        guildId: String,
        at: LocalDateTime = LocalDateTime.now(),
    ): Result<Unit, DomainError> =
        currentlyPlayingService.getByUserId(userId).andThen { currentlyPlaying ->
            if (currentlyPlaying.serverId == guildId) {
                val updatedEnd = TimeRecord.from(currentlyPlaying).copy(sessionEnd = at)
                val timeElapsed =
                    ChronoUnit.MILLIS.between(updatedEnd.sessionBegin, updatedEnd.sessionEnd)

                currentlyPlayingService.removeByUserId(userId)
                return if (timeElapsed >= 5000) {
                    // Remove first to eliminate possibility of data being sent to db
                    timerRepository.saveTimeRecord(updatedEnd)

                    Ok(Unit)
                } else {
                    logger.debug {
                        "Not logging for $userId. State change happened in $timeElapsed milliseconds"
                    }
                    Err(StateChangedTooFast(userId, updatedEnd))
                }
            }

            return Err(LoggingInDifferentServer(userId, guildId))
        }
}
