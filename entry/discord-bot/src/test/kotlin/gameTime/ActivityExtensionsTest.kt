package com.lurkerbot.gameTime

import com.google.common.truth.Truth.assertThat
import com.lurkerbot.mockActivity
import dev.kord.common.entity.ActivityType
import dev.kord.core.entity.Activity
import org.junit.Test

class ActivityExtensionsTest {
    private fun activity(
        name: String = "League of Legends",
        details: String? = "SR",
        state: String? = "In Game",
        smallText: String? = "Caitlyn",
        largeText: String? = "lv18",
    ): Activity = mockActivity(ActivityType.Game, name, details, state, smallText, largeText)

    /** Kord always returns an `Assets` object, whose text is null when Discord sent no assets. */
    private fun activityWithoutAssets(): Activity = activity(smallText = null, largeText = null)

    @Test
    fun `Activities are the same when every compared field matches`() {
        assertThat(activity().sameActivityAs(activity())).isTrue()
    }

    @Test
    fun `A difference in any one field makes activities different`() {
        val original = activity()

        assertThat(original.sameActivityAs(activity(name = "Dota 2"))).isFalse()
        assertThat(original.sameActivityAs(activity(details = "ARAM"))).isFalse()
        assertThat(original.sameActivityAs(activity(state = "In Lobby"))).isFalse()
        assertThat(original.sameActivityAs(activity(smallText = "Jinx"))).isFalse()
        assertThat(original.sameActivityAs(activity(largeText = "lv1"))).isFalse()
    }

    @Test
    fun `Activities without assets match each other but not one with assets`() {
        assertThat(activityWithoutAssets().sameActivityAs(activityWithoutAssets())).isTrue()
        assertThat(activityWithoutAssets().sameActivityAs(activity())).isFalse()
        assertThat(activity().sameActivityAs(activityWithoutAssets())).isFalse()
    }

    @Test
    fun `A missing activity is never the same, even as another missing activity`() {
        val missing: Activity? = null

        assertThat(missing.sameActivityAs(activity())).isFalse()
        assertThat(activity().sameActivityAs(missing)).isFalse()
        assertThat(missing.sameActivityAs(missing)).isFalse()
    }
}
