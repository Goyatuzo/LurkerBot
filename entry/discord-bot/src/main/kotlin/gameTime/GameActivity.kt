package com.lurkerbot.gameTime

import com.lurkerbot.core.gameTime.GameActivity
import dev.kord.common.entity.ActivityType
import dev.kord.core.entity.Activity

/** The game to record out of everything Discord shows the user doing. */
fun List<Activity>.firstGame(): GameActivity? {
    val game = firstOrNull { it.type == ActivityType.Game }

    return game?.toGameActivity()
}

private fun Activity.toGameActivity(): GameActivity =
    GameActivity(
        gameName = name,
        gameDetail = details,
        gameState = state,
        largeAssetText = assets?.largeText,
        smallAssetText = assets?.smallText,
    )
