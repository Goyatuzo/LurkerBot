package com.lurkerbot.core.gameTime

import com.lurkerbot.core.currentlyPlaying.CurrentlyPlaying
import java.time.LocalDateTime

data class TimeRecord(
    val sessionBegin: LocalDateTime,
    val sessionEnd: LocalDateTime,
    val gameName: String,
    val userId: String,
    val gameDetail: String?,
    val gameState: String?,
    val largeAssetText: String?,
    val smallAssetText: String?,
) {
    companion object {
        /** A session of [activity] that has just begun. */
        fun begin(
            userId: String,
            activity: GameActivity,
            at: LocalDateTime = LocalDateTime.now(),
        ): TimeRecord =
            TimeRecord(
                sessionBegin = at,
                sessionEnd = at,
                gameName = activity.gameName,
                userId = userId,
                gameDetail = activity.gameDetail,
                gameState = activity.gameState,
                largeAssetText = activity.largeAssetText,
                smallAssetText = activity.smallAssetText,
            )

        fun from(currentlyPlaying: CurrentlyPlaying) =
            TimeRecord(
                userId = currentlyPlaying.userId,
                gameName = currentlyPlaying.gameName,
                gameDetail = currentlyPlaying.gameDetail,
                gameState = currentlyPlaying.gameState,
                smallAssetText = currentlyPlaying.smallAssetText,
                largeAssetText = currentlyPlaying.largeAssetText,
                sessionBegin = currentlyPlaying.sessionBegin,
                sessionEnd = LocalDateTime.now(),
            )
    }
}
