package com.lurkerbot.core.page

import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import com.github.michaelbull.result.unwrap
import com.google.common.truth.Truth.assertThat
import com.lurkerbot.core.currentlyPlaying.CurrentlyPlaying
import com.lurkerbot.core.currentlyPlaying.CurrentlyPlayingRepository
import com.lurkerbot.core.currentlyPlaying.CurrentlyPlayingService
import com.lurkerbot.core.discordUser.DiscordUserRepository
import com.lurkerbot.core.discordUser.UserInDiscord
import com.lurkerbot.core.discordUser.UserService
import com.lurkerbot.core.error.UserNotFound
import com.lurkerbot.core.gameTime.GameTimeService
import com.lurkerbot.core.gameTime.TimeRecord
import com.lurkerbot.core.gameTime.TimeSummaryService
import com.lurkerbot.core.gameTime.TimerRepository
import com.lurkerbot.core.response.GameTimeDetailedSum
import com.lurkerbot.core.response.GameTimeSum
import com.lurkerbot.core.response.TimeGraphData
import com.lurkerbot.core.response.UserTimeStats
import com.lurkerbot.core.response.UserTimeStatsByGame
import io.mockk.called
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.LocalDateTime
import org.junit.Test

class PageServiceTest {
    private val userRepository = mockk<DiscordUserRepository>()
    private val timerRepository = mockk<TimerRepository>()
    private val currentlyPlayingRepository = mockk<CurrentlyPlayingRepository>()

    private val pageService =
        PageService(
            userService = UserService(userRepository),
            gameTimeService = GameTimeService(timerRepository),
            timerRepository = timerRepository,
            timeSummaryService = TimeSummaryService(timerRepository),
            currentlyPlayingService = CurrentlyPlayingService(currentlyPlayingRepository),
        )

    private val from = LocalDateTime.of(2022, 1, 1, 0, 0)
    private val user = UserInDiscord(discriminator = "0042", userId = "1234", username = "lurker")
    private val record =
        TimeRecord(
            sessionBegin = from,
            sessionEnd = from.plusHours(2),
            gameName = "game",
            userId = "1234",
            gameDetail = "detail",
            gameState = "state",
            largeAssetText = "large",
            smallAssetText = "small",
        )

    private fun detailedSum(
        time: Double,
        state: String? = null,
        detail: String? = null,
        smallAsset: String? = null,
        largeAsset: String? = null,
    ) = GameTimeDetailedSum(time, state, detail, smallAsset, largeAsset)

    @Test
    fun `An unknown user has no stats, and none are queried`() {
        every { userRepository.getUserInDiscord("1234") } returns null

        assertThat(pageService.getUserTimeStatsByDiscordId("1234", from))
            .isEqualTo(Err(UserNotFound))
        assertThat(pageService.getTimesForDiscordUserByIdAndGame("1234", "game", from))
            .isEqualTo(Err(UserNotFound))
        verify { timerRepository wasNot called }
    }

    @Test
    fun `A user with no records gets empty stats`() {
        every { userRepository.getUserInDiscord("1234") } returns user
        every { timerRepository.getSummedTimeRecordsFor("1234", from) } returns emptyList()
        every { timerRepository.mostRecentEntries("1234", 8) } returns emptyList()
        every { currentlyPlayingRepository.getByDiscordUserId("1234") } returns null

        assertThat(pageService.getUserTimeStatsByDiscordId("1234", from))
            .isEqualTo(Ok(UserTimeStats.of(user, emptyList(), emptyList(), null)))
    }

    @Test
    fun `A user's stats include their totals, eight latest sessions and current game`() {
        val sums = listOf(mockk<GameTimeSum>())
        val currentlyPlaying = CurrentlyPlaying.from(record, serverId = "server")
        every { userRepository.getUserInDiscord("1234") } returns user
        every { timerRepository.getSummedTimeRecordsFor("1234", from) } returns sums
        every { timerRepository.mostRecentEntries("1234", 8) } returns
            listOf(record, record.copy(gameName = "older game"))
        every { currentlyPlayingRepository.getByDiscordUserId("1234") } returns currentlyPlaying

        val actual = pageService.getUserTimeStatsByDiscordId("1234", from).unwrap()

        assertThat(actual.userInfo).isEqualTo(user)
        assertThat(actual.gameTimeSum).isEqualTo(sums)
        assertThat(actual.mostRecent.map { it.gameName })
            .containsExactly("game", "older game")
            .inOrder()
        assertThat(actual.currentlyPlaying).isEqualTo(currentlyPlaying)
    }

    @Test
    fun `Time in a game is totalled per property, longest first, leaving out missing values`() {
        val stats =
            listOf(
                detailedSum(1.0, "In Lobby", "SR", smallAsset = "Jinx", largeAsset = "lv1"),
                detailedSum(2.0, "In Game", "SR", smallAsset = "Caitlyn", largeAsset = "lv18"),
                detailedSum(4.0, "In Game", "ARAM", smallAsset = "Jinx", largeAsset = "lv18"),
                detailedSum(8.0, state = null, detail = "", smallAsset = null, largeAsset = ""),
            )
        every { userRepository.getUserInDiscord("1234") } returns user
        every { timerRepository.getSummedGameTimeRecordsFor("1234", "game", from) } returns stats

        assertThat(pageService.getTimesForDiscordUserByIdAndGame("1234", "game", from))
            .isEqualTo(
                Ok(
                    UserTimeStatsByGame.of(
                        userInfo = user,
                        gameName = "game",
                        gameTime = stats,
                        byGameState =
                            listOf(
                                TimeGraphData.of("In Game", 6.0),
                                TimeGraphData.of("In Lobby", 1.0),
                            ),
                        byGameDetail =
                            listOf(TimeGraphData.of("ARAM", 4.0), TimeGraphData.of("SR", 3.0)),
                        bySmallAsset =
                            listOf(TimeGraphData.of("Jinx", 5.0), TimeGraphData.of("Caitlyn", 2.0)),
                        byLargeAsset =
                            listOf(TimeGraphData.of("lv18", 6.0), TimeGraphData.of("lv1", 1.0)),
                    ),
                ),
            )
    }
}
