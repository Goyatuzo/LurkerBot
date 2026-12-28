package com.lurkerbot.core.gameTime

import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import com.google.common.truth.Truth.assertThat
import com.lurkerbot.core.currentlyPlaying.CurrentlyPlaying
import com.lurkerbot.core.currentlyPlaying.CurrentlyPlayingRepository
import com.lurkerbot.core.currentlyPlaying.CurrentlyPlayingService
import com.lurkerbot.core.error.*
import io.mockk.*
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import org.junit.After
import org.junit.Test

class TimerServiceTest {
    private val serverId = "test server"

    private val timerRepository = mockk<TimerRepository>()
    private val currentlyPlayingService = mockk<CurrentlyPlayingService>()

    private val gameTimer = TimerService(timerRepository, currentlyPlayingService)

    private val basicTimeRecord =
        TimeRecord(
            sessionBegin = LocalDateTime.now(),
            sessionEnd = LocalDateTime.now(),
            gameName = "game",
            userId = "test",
            gameDetail = "Detail",
            gameState = "State",
            largeAssetText = "",
            smallAssetText = "",
        )

    @After
    fun teardown() {
        clearMocks(timerRepository)
        clearMocks(currentlyPlayingService)
    }

    private fun setupCurrentlyPlayingService(currentlyPlaying: CurrentlyPlaying) {
        every {
            currentlyPlayingService.isUserCurrentlyPlayingById(currentlyPlaying.userId)
        } returns true
        every { currentlyPlayingService.getByUserId(currentlyPlaying.userId) } returns
            Ok(currentlyPlaying)
        every { currentlyPlayingService.removeByUserId(currentlyPlaying.userId) } returns Unit
    }

    @Test
    fun `A person can start playing a game and an hour later, successfully ends logging`() {
        val later = LocalDateTime.now().plusHours(1)
        val toInsert = basicTimeRecord.copy()
        val toPlaying = CurrentlyPlaying.from(toInsert, serverId)
        setupCurrentlyPlayingService(toPlaying)
        every { timerRepository.saveTimeRecord(any()) } returns Unit

        gameTimer.beginLogging("test", serverId, toInsert)
        val actual = gameTimer.endLogging("test", serverId, later)
        assertThat(actual).isEqualTo(Ok(Unit))

        verify(exactly = 1) { timerRepository.saveTimeRecord(toInsert.copy(sessionEnd = later)) }

        confirmVerified(timerRepository)
    }

    @Test
    fun `When duplicate user and game beings logging, error is returned`() {
        val toInsert = basicTimeRecord.copy()
        val secondGame = basicTimeRecord.copy(gameState = "Updated State")
        val toPlaying = CurrentlyPlaying.from(toInsert, serverId)
        setupCurrentlyPlayingService(toPlaying)
        every { timerRepository.saveTimeRecord(any()) } returns Unit

        gameTimer.beginLogging("test", serverId, toInsert)
        val error = gameTimer.beginLogging("test", serverId, secondGame)

        assertThat(error).isEqualTo(Err(GameIsAlreadyLogging("test", secondGame)))
    }

    /** Remembers sessions like the real repository, for tests that depend on earlier calls. */
    private class InMemoryCurrentlyPlayingRepository : CurrentlyPlayingRepository {
        private val sessions = mutableMapOf<String, CurrentlyPlaying>()

        override fun save(currentlyPlaying: CurrentlyPlaying) {
            sessions[currentlyPlaying.userId] = currentlyPlaying
        }

        override fun getByDiscordUserId(userId: String): CurrentlyPlaying? = sessions[userId]

        override fun removeByDiscordUserId(userId: String) {
            sessions.remove(userId)
        }

        override fun clearCurrentlyPlaying() = sessions.clear()
    }

    private val sessions = InMemoryCurrentlyPlayingRepository()
    private val statefulGameTimer = TimerService(timerRepository, CurrentlyPlayingService(sessions))

    @Test
    fun `When two servers log the same user, only the server that began first can end and save`() {
        val begin = LocalDateTime.of(2020, 1, 1, 1, 0, 0)
        val end = begin.plusHours(1)
        val first = basicTimeRecord.copy(sessionBegin = begin)
        val second = basicTimeRecord.copy(sessionBegin = begin.plusSeconds(1))
        every { timerRepository.saveTimeRecord(any()) } returns Unit

        assertThat(statefulGameTimer.beginLogging("test", "server 1", first)).isEqualTo(Ok(Unit))
        assertThat(statefulGameTimer.beginLogging("test", "server 2", second))
            .isEqualTo(Err(GameIsAlreadyLogging("test", second)))

        assertThat(statefulGameTimer.endLogging("test", "server 2", end))
            .isEqualTo(Err(LoggingInDifferentServer("test", "server 2")))
        verify { timerRepository wasNot called }
        assertThat(sessions.getByDiscordUserId("test"))
            .isEqualTo(CurrentlyPlaying.from(first, "server 1"))

        assertThat(statefulGameTimer.endLogging("test", "server 1", end)).isEqualTo(Ok(Unit))
        assertThat(sessions.getByDiscordUserId("test")).isNull()

        verify(exactly = 1) { timerRepository.saveTimeRecord(first.copy(sessionEnd = end)) }
        confirmVerified(timerRepository)
    }

    @Test
    fun `A session just under five seconds is closed without being saved`() {
        val begin = LocalDateTime.of(2020, 1, 1, 1, 0, 0)
        val end = begin.plus(4999, ChronoUnit.MILLIS)
        val record = basicTimeRecord.copy(sessionBegin = begin)

        statefulGameTimer.beginLogging("test", serverId, record)
        val actual = statefulGameTimer.endLogging("test", serverId, end)

        assertThat(actual)
            .isEqualTo(Err(StateChangedTooFast("test", record.copy(sessionEnd = end))))
        assertThat(sessions.getByDiscordUserId("test")).isNull()
        verify { timerRepository wasNot called }
    }

    @Test
    fun `A session of exactly five seconds is saved`() {
        val begin = LocalDateTime.of(2020, 1, 1, 1, 0, 0)
        val end = begin.plusSeconds(5)
        val record = basicTimeRecord.copy(sessionBegin = begin)
        every { timerRepository.saveTimeRecord(any()) } returns Unit

        statefulGameTimer.beginLogging("test", serverId, record)
        val actual = statefulGameTimer.endLogging("test", serverId, end)

        assertThat(actual).isEqualTo(Ok(Unit))
        assertThat(sessions.getByDiscordUserId("test")).isNull()
        verify(exactly = 1) { timerRepository.saveTimeRecord(record.copy(sessionEnd = end)) }
    }

    @Test
    fun `Should not be be able to save logging that never started`() {
        every { timerRepository.saveTimeRecord(any()) } returns Unit
        every { currentlyPlayingService.getByUserId(any()) } returns
            Err(NeverStartedPlaying("test"))

        val actual =
            gameTimer.endLogging(
                "test",
                serverId,
            )
        assertThat(actual).isEqualTo(Err(NeverStartedPlaying("test")))

        verify { timerRepository wasNot Called }

        confirmVerified(timerRepository)
    }

    @Test
    fun `When logging ends, a new one should be able to start`() {
        val now = LocalDateTime.now().plusHours(1)
        val toInsert = basicTimeRecord.copy()

        val toPlaying = CurrentlyPlaying.from(toInsert, serverId)

        every { currentlyPlayingService.isUserCurrentlyPlayingById(toPlaying.userId) } returns
            true andThen
            false
        every { currentlyPlayingService.getByUserId(toPlaying.userId) } returns Ok(toPlaying)
        every { currentlyPlayingService.removeByUserId(toPlaying.userId) } returns Unit
        every { currentlyPlayingService.save(any()) } returns Unit
        every { timerRepository.saveTimeRecord(any()) } returns Unit

        gameTimer.beginLogging("test", serverId, toInsert)
        gameTimer.endLogging("test", serverId, now)
        val begin = gameTimer.beginLogging("test", serverId, toInsert)
        assertThat(begin).isEqualTo(Ok(Unit))
    }

    @Test
    fun `Playing a game for milliseconds is not valid`() {
        val now = LocalDateTime.now()
        val toInsert = basicTimeRecord.copy()

        val toPlaying = CurrentlyPlaying.from(toInsert, serverId)
        setupCurrentlyPlayingService(toPlaying)
        every { timerRepository.saveTimeRecord(any()) } returns Unit

        gameTimer.beginLogging("test", serverId, toInsert)
        val actual = gameTimer.endLogging("test", serverId, now)
        assertThat(actual)
            .isEqualTo(Err(StateChangedTooFast("test", toInsert.copy(sessionEnd = now))))

        verify { timerRepository wasNot called }

        confirmVerified(timerRepository)
    }

    private val playing = GameActivity("game", "Detail", "State", "Large", "Small")
    private val hourAgo = LocalDateTime.now().minusHours(1)
    private val openSession =
        CurrentlyPlaying.from(
            TimeRecord.begin("test", playing).copy(sessionBegin = hourAgo),
            serverId,
        )

    private fun openGame(): GameActivity? =
        sessions.getByDiscordUserId("test")?.let {
            GameActivity(
                it.gameName,
                it.gameDetail,
                it.gameState,
                it.largeAssetText,
                it.smallAssetText,
            )
        }

    @Test
    fun `Starting a game begins a session with everything known about it`() {
        val before = LocalDateTime.now()
        statefulGameTimer.changeActivity("test", serverId, previous = null, current = playing)

        assertThat(openGame()).isEqualTo(playing)
        val session = sessions.getByDiscordUserId("test")!!
        assertThat(session.serverId).isEqualTo(serverId)
        assertThat(session.sessionBegin).isAtLeast(before)
        assertThat(session.sessionBegin).isAtMost(LocalDateTime.now())
    }

    @Test
    fun `A change in any part of the activity ends the session and begins another`() {
        every { timerRepository.saveTimeRecord(any()) } returns Unit
        val changes =
            listOf(
                playing.copy(gameName = "other"),
                playing.copy(gameDetail = null),
                playing.copy(gameState = "other"),
                playing.copy(largeAssetText = "other"),
                playing.copy(smallAssetText = null),
            )

        changes.forEach { changed ->
            sessions.save(openSession)

            statefulGameTimer.changeActivity("test", serverId, playing, changed)

            assertThat(openGame()).isEqualTo(changed)
        }
        verify(exactly = changes.size) {
            timerRepository.saveTimeRecord(
                match { it.sessionBegin == hourAgo && it.gameState == "State" },
            )
        }
    }

    @Test
    fun `An update that doesn't change the activity leaves the session alone`() {
        sessions.save(openSession)

        statefulGameTimer.changeActivity("test", serverId, playing, playing.copy())

        assertThat(sessions.getByDiscordUserId("test")).isEqualTo(openSession)
        verify { timerRepository wasNot called }
    }

    @Test
    fun `An update that doesn't change the activity begins a session if there is none`() {
        statefulGameTimer.changeActivity("test", serverId, playing, playing)

        assertThat(openGame()).isEqualTo(playing)
    }

    @Test
    fun `A game with no known earlier activity ends any open session before beginning`() {
        every { timerRepository.saveTimeRecord(any()) } returns Unit
        sessions.save(openSession)
        val other = GameActivity("other")

        statefulGameTimer.changeActivity("test", serverId, previous = null, current = other)

        assertThat(openGame()).isEqualTo(other)
        verify(exactly = 1) { timerRepository.saveTimeRecord(match { it.gameName == "game" }) }
    }

    @Test
    fun `Not playing ends the session, whatever came before`() {
        every { timerRepository.saveTimeRecord(any()) } returns Unit

        listOf(playing, null).forEach { previous ->
            sessions.save(openSession)
            statefulGameTimer.changeActivity("test", serverId, previous, current = null)
            assertThat(openGame()).isNull()
        }
        verify(exactly = 2) { timerRepository.saveTimeRecord(any()) }
    }

    @Test
    fun `A change reported by another guild leaves the session alone`() {
        sessions.save(openSession)

        statefulGameTimer.changeActivity("test", "other", playing, GameActivity("other"))
        statefulGameTimer.changeActivity("test", "other", playing, null)

        assertThat(sessions.getByDiscordUserId("test")).isEqualTo(openSession)
        verify { timerRepository wasNot called }
    }

    @Test
    fun `The old session ends and the new one begins when the change happened`() {
        every { timerRepository.saveTimeRecord(any()) } returns Unit
        sessions.save(openSession)
        val changedAt = hourAgo.plusMinutes(10)

        statefulGameTimer.changeActivity(
            "test",
            serverId,
            playing,
            GameActivity("other"),
            changedAt,
        )

        verify(exactly = 1) { timerRepository.saveTimeRecord(match { it.sessionEnd == changedAt }) }
        assertThat(sessions.getByDiscordUserId("test")!!.sessionBegin).isEqualTo(changedAt)
    }
}
