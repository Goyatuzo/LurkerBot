package com.lurkerbot.core.currentlyPlaying

import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import com.google.common.truth.Truth.assertThat
import com.lurkerbot.core.error.NeverStartedPlaying
import com.lurkerbot.core.gameTime.TimeRecord
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.LocalDateTime
import org.junit.Test

class CurrentlyPlayingServiceTest {
    private val repository = mockk<CurrentlyPlayingRepository>(relaxUnitFun = true)
    private val service = CurrentlyPlayingService(repository)

    private val session =
        CurrentlyPlaying.from(
            TimeRecord(
                sessionBegin = LocalDateTime.of(2022, 1, 1, 0, 0),
                sessionEnd = LocalDateTime.of(2022, 1, 1, 0, 0),
                gameName = "game",
                userId = "1234",
                gameDetail = null,
                gameState = null,
                largeAssetText = null,
                smallAssetText = null,
            ),
            serverId = "server",
        )

    @Test
    fun `A user with an open session is currently playing it`() {
        every { repository.getByDiscordUserId("1234") } returns session

        assertThat(service.isUserCurrentlyPlayingById("1234")).isTrue()
        assertThat(service.getByUserId("1234")).isEqualTo(Ok(session))
    }

    @Test
    fun `A user without an open session never started playing`() {
        every { repository.getByDiscordUserId("1234") } returns null

        assertThat(service.isUserCurrentlyPlayingById("1234")).isFalse()
        assertThat(service.getByUserId("1234")).isEqualTo(Err(NeverStartedPlaying("1234")))
    }

    @Test
    fun `Saving, removing and clearing are passed on to the repository`() {
        service.save(session)
        service.removeByUserId("1234")
        service.clearAll()

        verify(exactly = 1) {
            repository.save(session)
            repository.removeByDiscordUserId("1234")
            repository.clearCurrentlyPlaying()
        }
        confirmVerified(repository)
    }
}
