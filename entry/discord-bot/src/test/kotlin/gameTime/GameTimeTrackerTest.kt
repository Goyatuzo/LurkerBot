package gameTime

import com.github.michaelbull.result.Ok
import com.lurkerbot.core.gameTime.GameActivity
import com.lurkerbot.core.gameTime.TimeRecord
import com.lurkerbot.core.gameTime.TimerService
import com.lurkerbot.discordUser.UserTracker
import com.lurkerbot.gameTime.GameTimeTracker
import com.lurkerbot.mockActivity
import com.lurkerbot.testUser
import dev.kord.common.entity.ActivityType
import dev.kord.common.entity.Snowflake
import dev.kord.core.entity.Activity
import dev.kord.core.entity.Guild
import dev.kord.core.entity.Member
import dev.kord.core.entity.User
import dev.kord.core.event.gateway.ReadyEvent
import dev.kord.core.event.user.PresenceUpdateEvent
import io.mockk.*
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test

class GameTimeTrackerTest {
    private val gameTimer = mockk<TimerService>()
    private val userTracker = mockk<UserTracker>()

    private val gameTimerTracker = GameTimeTracker(gameTimer, userTracker)

    private fun setupMockUser(mockedUser: User, isBot: Boolean) {
        every { mockedUser.isBot } returns isBot
    }

    private val userAId = (1234).toULong()
    private val guildAId = (4321).toULong()
    private val guildBId = (7890).toULong()

    private val leagueOfLegendsActivity =
        mockActivity(ActivityType.Game, "League of Legends", "SR", "In Game", "Caitlyn", "lv18")

    @Before
    fun setup() {
        every { userTracker.userIsBeingTracked(any()) } returns true
    }

    @Test
    fun `A bot doesn't call anything`() = runBlocking {
        val botUser = mockkClass(User::class)
        val botUserEvent = mockkClass(PresenceUpdateEvent::class)

        setupMockUser(botUser, true)
        every { botUserEvent.user.id } returns Snowflake(userAId)
        coEvery { botUserEvent.getUser() } returns botUser

        gameTimerTracker.processEvent(botUserEvent)

        verify {
            gameTimer wasNot called
            userTracker.userIsBeingTracked("1234")
        }

        confirmVerified(gameTimer, userTracker)
    }

    private val userId = userAId.toString()
    private val guildA = guildAId.toString()
    private val guildB = guildBId.toString()

    private val spotify = mockActivity(ActivityType.Listening, "Spotify")
    private val dota = mockActivity(ActivityType.Game, "Dota 2")

    /** [old] is null when Discord has no earlier presence for the user. */
    private fun presenceEvent(
        old: List<Activity>?,
        current: List<Activity>,
        guildId: ULong = guildAId,
    ): PresenceUpdateEvent {
        val event = mockk<PresenceUpdateEvent>()
        every { event.user.id } returns Snowflake(userId)
        coEvery { event.getUser() } returns testUser(userId)
        every { event.guildId } returns Snowflake(guildId)
        every { event.presence.activities } returns current
        if (old == null) {
            every { event.old } returns null
        } else {
            every { event.old?.activities } returns old
        }

        return event
    }

    private fun mockMember(id: String, activities: List<Activity>?): Member {
        val member = mockk<Member>()
        every { member.id } returns Snowflake(id)
        if (activities == null) {
            coEvery { member.getPresenceOrNull() } returns null
        } else {
            coEvery { member.getPresenceOrNull()?.activities } returns activities
        }

        return member
    }

    private fun mockGuild(id: String, vararg members: Member): Guild {
        val guild = mockk<Guild>()
        every { guild.id } returns Snowflake(id)
        every { guild.members } returns flowOf(*members)

        return guild
    }

    private fun readyEvent(vararg guilds: Guild): ReadyEvent {
        val event = mockk<ReadyEvent>()
        coEvery { event.getGuilds() } returns flowOf(*guilds)

        return event
    }

    private fun acceptAllLogging() {
        every { gameTimer.beginLogging(any(), any(), any()) } returns Ok(Unit)
        every { gameTimer.changeActivity(any(), any(), any(), any()) } returns Unit
    }

    @Test
    fun `An untracked user is ignored`() = runBlocking {
        every { userTracker.userIsBeingTracked(userId) } returns false

        val event = presenceEvent(old = listOf(), current = listOf(dota))

        gameTimerTracker.processEvent(event)

        verify { gameTimer wasNot called }
        // It can take a request to Discord, which would hold up everyone else's updates.
        coVerify(exactly = 0) { event.getUser() }
    }

    @Test
    fun `The games before and after an update are passed on`() = runBlocking {
        acceptAllLogging()

        gameTimerTracker.processEvent(
            presenceEvent(
                old = listOf(spotify, leagueOfLegendsActivity),
                current = listOf(spotify, dota, leagueOfLegendsActivity),
            ),
        )

        verify(exactly = 1) {
            gameTimer.changeActivity(
                userId,
                guildA,
                previous = GameActivity("League of Legends", "SR", "In Game", "lv18", "Caitlyn"),
                current = GameActivity("Dota 2"),
            )
        }
        confirmVerified(gameTimer)
    }

    @Test
    fun `No earlier presence is the same as no earlier game`() = runBlocking {
        acceptAllLogging()

        gameTimerTracker.processEvent(presenceEvent(old = null, current = listOf(dota)))

        verify(exactly = 1) {
            gameTimer.changeActivity(userId, guildA, null, GameActivity("Dota 2"))
        }
    }

    @Test
    fun `Stopping a game is passed on even if another activity goes on`() = runBlocking {
        acceptAllLogging()

        gameTimerTracker.processEvent(
            presenceEvent(old = listOf(dota, spotify), current = listOf(spotify)),
        )

        verify(exactly = 1) {
            gameTimer.changeActivity(userId, guildA, GameActivity("Dota 2"), null)
        }
    }

    @Test
    fun `The same update from a second guild is passed on with that guild's id`() = runBlocking {
        acceptAllLogging()

        gameTimerTracker.processEvent(presenceEvent(listOf(), listOf(dota), guildAId))
        gameTimerTracker.processEvent(presenceEvent(listOf(), listOf(dota), guildBId))

        // TimerService relies on the guild id to reject the second guild's calls.
        verifySequence {
            gameTimer.changeActivity(userId, guildA, any(), any())
            gameTimer.changeActivity(userId, guildB, any(), any())
        }
    }

    @Test
    fun `On startup only tracked members who are playing begin logging`() = runBlocking {
        acceptAllLogging()
        every { userTracker.userIsBeingTracked("4") } returns false

        gameTimerTracker.initialize(
            readyEvent(
                mockGuild(
                    guildA,
                    mockMember("1", listOf(spotify, leagueOfLegendsActivity, dota)),
                    mockMember("2", listOf(spotify)),
                    mockMember("3", activities = null),
                    mockMember("4", listOf(dota)),
                ),
            ),
        )

        verify(exactly = 1) {
            gameTimer.beginLogging(
                "1",
                guildA,
                match {
                    val expected =
                        TimeRecord(
                            sessionBegin = it.sessionBegin,
                            sessionEnd = it.sessionEnd,
                            gameName = "League of Legends",
                            userId = "1",
                            gameDetail = "SR",
                            gameState = "In Game",
                            largeAssetText = "lv18",
                            smallAssetText = "Caitlyn",
                        )
                    it == expected
                },
            )
        }
        confirmVerified(gameTimer)
    }

    @Test
    fun `On startup a member of several guilds is passed on once per guild`() = runBlocking {
        acceptAllLogging()

        gameTimerTracker.initialize(
            readyEvent(
                mockGuild(guildA, mockMember(userId, listOf(dota))),
                mockGuild(guildB, mockMember(userId, listOf(dota))),
            ),
        )

        // TimerService keeps the first and rejects the rest.
        verifySequence {
            gameTimer.beginLogging(userId, guildA, any())
            gameTimer.beginLogging(userId, guildB, any())
        }
    }
}
