package com.lurkerbot.gameTime

import com.google.common.truth.Truth.assertThat
import com.lurkerbot.core.gameTime.GameActivity
import com.lurkerbot.mockActivity
import dev.kord.common.entity.ActivityType
import org.junit.Test

class GameActivityTest {
    private val spotify = mockActivity(ActivityType.Listening, "Spotify")
    private val dota = mockActivity(ActivityType.Game, "Dota 2")

    @Test
    fun `Every field of the game is passed on`() {
        val activity =
            mockActivity(
                ActivityType.Game,
                gameName = "League of Legends",
                gameDetails = "SR",
                gameState = "In Game",
                smallTextAsset = "Caitlyn",
                largeTextAsset = "lv18",
            )

        assertThat(listOf(activity).firstGame())
            .isEqualTo(
                GameActivity(
                    gameName = "League of Legends",
                    gameDetail = "SR",
                    gameState = "In Game",
                    largeAssetText = "lv18",
                    smallAssetText = "Caitlyn",
                ),
            )
    }

    @Test
    fun `The first game is used when there are several activities`() {
        val other = mockActivity(ActivityType.Game, "League of Legends")

        assertThat(listOf(spotify, dota, other).firstGame()).isEqualTo(GameActivity("Dota 2"))
    }

    @Test
    fun `Activities other than games don't count`() {
        val others =
            listOf(
                spotify,
                mockActivity(ActivityType.Streaming, "Twitch"),
                mockActivity(ActivityType.Watching, "YouTube"),
                mockActivity(ActivityType.Custom, "Custom Status"),
                mockActivity(ActivityType.Competing, "Tournament"),
            )

        assertThat(others.firstGame()).isNull()
    }
}
