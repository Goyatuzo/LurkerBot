package com.lurkerbot.core.response

import com.google.common.truth.Truth.assertThat
import com.lurkerbot.core.gameTime.TimeRecord
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.time.Duration
import java.time.LocalDateTime
import org.junit.After
import org.junit.Before
import org.junit.Test

class RecentlyPlayedTest {
    private val now = LocalDateTime.of(2022, 1, 1, 12, 0)

    @Before
    fun setup() {
        mockkStatic(LocalDateTime::class)
        every { LocalDateTime.now() } returns now
    }

    @After
    fun teardown() {
        unmockkStatic(LocalDateTime::class)
    }

    private fun record(
        endedAgo: Duration = Duration.ZERO,
        played: Duration = Duration.ofHours(1),
    ): TimeRecord {
        val sessionEnd = now.minus(endedAgo)

        return TimeRecord(
            sessionBegin = sessionEnd.minus(played),
            sessionEnd = sessionEnd,
            gameName = "game",
            userId = "1234",
            gameDetail = "detail",
            gameState = "state",
            largeAssetText = "large",
            smallAssetText = "small",
        )
    }

    private fun playedAgo(seconds: Long): String =
        RecentlyPlayed.from(record(endedAgo = Duration.ofSeconds(seconds))).playedAgo

    @Test
    fun `Time since playing is shown in the largest whole unit up to hours`() {
        assertThat(playedAgo(0)).isEqualTo("0 second(s)")
        assertThat(playedAgo(59)).isEqualTo("59 second(s)")
        assertThat(playedAgo(60)).isEqualTo("1 minute(s)")
        assertThat(playedAgo(3599)).isEqualTo("59 minute(s)")
        assertThat(playedAgo(3600)).isEqualTo("1 hour(s)")
        assertThat(playedAgo(48 * 3600)).isEqualTo("48 hour(s)")
    }

    @Test
    fun `Time played is in hours and ignores part minutes`() {
        fun timePlayed(played: Duration) = RecentlyPlayed.from(record(played = played)).timePlayed

        assertThat(timePlayed(Duration.ofMinutes(90))).isEqualTo(1.5)
        assertThat(timePlayed(Duration.ofSeconds(90 * 60 + 59))).isEqualTo(1.5)
        assertThat(timePlayed(Duration.ofSeconds(59))).isEqualTo(0.0)
    }

    @Test
    fun `The game's details are copied over`() {
        assertThat(RecentlyPlayed.from(record()))
            .isEqualTo(
                RecentlyPlayed(
                    gameName = "game",
                    gameDetail = "detail",
                    gameState = "state",
                    smallAssetText = "small",
                    largeAssetText = "large",
                    timePlayed = 1.0,
                    playedAgo = "0 second(s)",
                ),
            )
    }
}
