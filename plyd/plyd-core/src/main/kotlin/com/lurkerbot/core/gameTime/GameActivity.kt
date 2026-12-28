package com.lurkerbot.core.gameTime

/**
 * The game a user is playing and what they are doing in it. When any of these change, a new session
 * begins.
 */
data class GameActivity(
    val gameName: String,
    val gameDetail: String? = null,
    val gameState: String? = null,
    val largeAssetText: String? = null,
    val smallAssetText: String? = null,
)
