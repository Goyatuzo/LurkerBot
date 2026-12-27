package gameTime

import com.github.michaelbull.result.Ok
import com.google.common.truth.Truth.assertThat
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
import org.junit.After
import org.junit.Before
import org.junit.Test

class GameTimeTrackerTest {
    private val gameTimer = mockk<TimerService>()
    private val userTracker = mockk<UserTracker>()

    private val gameTimerTracker = GameTimeTracker(gameTimer, userTracker)

    private fun setupMockEvent(mockedEvent: PresenceUpdateEvent, guildId: ULong, mockedUser: User) {
        every { mockedEvent.guildId.value } returns guildId
        coEvery { mockedEvent.getUser() } returns mockedUser
    }

    private fun setupMockUser(mockedUser: User, isBot: Boolean, userId: ULong) {
        every { mockedUser.isBot } returns isBot
        every { mockedUser.id.value } returns userId
    }

    private val userA = mockkClass(User::class)
    private val userAEvent = mockkClass(PresenceUpdateEvent::class)
    private val userAPostEvent = mockkClass(PresenceUpdateEvent::class)

    private val userAId = (1234).toULong()
    private val guildAId = (4321).toULong()
    private val guildBId = (7890).toULong()

    private val leagueOfLegendsActivity =
        mockActivity(ActivityType.Game, "League of Legends", "SR", "In Game", "Caitlyn", "lv18")
    private val leagueOfLegendsActivityTwo =
        mockActivity(ActivityType.Game, "League of Legends", "In Lobby")

    @Before
    fun setup() {
        setupMockUser(userA, false, userAId)

        setupMockEvent(userAEvent, guildAId, userA)
        setupMockEvent(userAPostEvent, guildAId, userA)

        every { userTracker.userIsBeingTracked(any()) } returns true
    }

    @After
    fun teardown() {
        clearMocks(userA, userAEvent)
    }

    @Test
    fun `A bot doesn't call anything`() = runBlocking {
        val botUser = mockkClass(User::class)
        val botUserEvent = mockkClass(PresenceUpdateEvent::class)

        setupMockUser(botUser, true, userAId)
        coEvery { botUserEvent.getUser() } returns botUser

        gameTimerTracker.processEvent(botUserEvent)

        verify {
            gameTimer wasNot called
            userTracker.userIsBeingTracked("1234")
        }

        confirmVerified(gameTimer, userTracker)
    }

    @Test
    fun `A user in a single server starts playing a game starts getting logged`() = runBlocking {
        every { userAEvent.presence.activities } returns listOf(leagueOfLegendsActivity)
        every { userAEvent.old?.activities } returns listOf()
        every { gameTimer.endLogging(any(), any(), any()) } returns Ok(Unit)
        every { gameTimer.beginLogging(userAId.toString(), guildAId.toString(), any()) } returns
            Ok(Unit)

        gameTimerTracker.processEvent(userAEvent)

        verifyOrder {
            userTracker.userIsBeingTracked(userAId.toString())
            gameTimer.endLogging(any(), any(), any())
            gameTimer.beginLogging(
                userAId.toString(),
                guildAId.toString(),
                withArg {
                    assertThat(it.gameName).isEqualTo("League of Legends")
                    assertThat(it.gameDetail).isEqualTo("SR")
                    assertThat(it.gameState).isEqualTo("In Game")
                    assertThat(it.smallAssetText).isEqualTo("Caitlyn")
                    assertThat(it.largeAssetText).isEqualTo("lv18")
                },
            )
        }

        confirmVerified(gameTimer, userTracker)
    }

    @Test
    fun `A user in a single server plays 1 game that and its Presence updates`() = runBlocking {
        every { userAEvent.presence.activities } returns listOf(leagueOfLegendsActivity)
        every { userAEvent.old?.activities } returns listOf()
        every { userAPostEvent.presence.activities } returns listOf(leagueOfLegendsActivityTwo)
        every { userAPostEvent.old?.activities } returns listOf(leagueOfLegendsActivity)
        every { gameTimer.beginLogging(userAId.toString(), guildAId.toString(), any()) } returns
            Ok(Unit)
        every { gameTimer.endLogging(userAId.toString(), guildAId.toString(), any()) } returns
            Ok(Unit)

        // User starts playing a game
        gameTimerTracker.processEvent(userAEvent)
        // The game's presence changes
        gameTimerTracker.processEvent(userAPostEvent)

        verify { userTracker.userIsBeingTracked(userAId.toString()) }

        verifyOrder {
            gameTimer.endLogging(userAId.toString(), guildAId.toString(), any())
            gameTimer.beginLogging(
                userAId.toString(),
                guildAId.toString(),
                withArg {
                    assertThat(it.gameName).isEqualTo("League of Legends")
                    assertThat(it.gameDetail).isEqualTo("SR")
                    assertThat(it.gameState).isEqualTo("In Game")
                    assertThat(it.smallAssetText).isEqualTo("Caitlyn")
                    assertThat(it.largeAssetText).isEqualTo("lv18")
                },
            )
            gameTimer.endLogging(userAId.toString(), guildAId.toString(), any())
            gameTimer.beginLogging(
                userAId.toString(),
                guildAId.toString(),
                withArg {
                    assertThat(it.gameName).isEqualTo("League of Legends")
                    assertThat(it.gameDetail).isEqualTo("In Lobby")
                    assertThat(it.gameState).isNull()
                    assertThat(it.smallAssetText).isNull()
                    assertThat(it.largeAssetText).isNull()
                },
            )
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
        every { gameTimer.endLogging(any(), any(), any()) } returns Ok(Unit)
    }

    @Test
    fun `An untracked user is ignored`() = runBlocking {
        every { userTracker.userIsBeingTracked(userId) } returns false

        gameTimerTracker.processEvent(presenceEvent(old = listOf(), current = listOf(dota)))

        verify { gameTimer wasNot called }
    }

    @Test
    fun `Stopping a game only ends logging`() = runBlocking {
        acceptAllLogging()

        gameTimerTracker.processEvent(presenceEvent(old = listOf(dota), current = listOf()))

        verify(exactly = 1) { gameTimer.endLogging(userId, guildA, any()) }
        confirmVerified(gameTimer)
    }

    @Test
    fun `An update that doesn't change the game keeps the session open`() = runBlocking {
        acceptAllLogging()

        gameTimerTracker.processEvent(
            presenceEvent(old = listOf(dota), current = listOf(dota, spotify)),
        )

        // TimerService rejects this call when the session is already open.
        verify(exactly = 1) {
            gameTimer.beginLogging(userId, guildA, match { it.gameName == "Dota 2" })
        }
        confirmVerified(gameTimer)
    }

    @Test
    fun `Only the first game counts when checking whether the game changed`() = runBlocking {
        acceptAllLogging()
        val activities = listOf(spotify, dota, leagueOfLegendsActivity)

        gameTimerTracker.processEvent(presenceEvent(old = activities, current = activities))

        verify(exactly = 0) { gameTimer.endLogging(any(), any(), any()) }
    }

    @Test
    fun `Switching games ends the first and begins the second`() = runBlocking {
        acceptAllLogging()

        gameTimerTracker.processEvent(
            presenceEvent(old = listOf(leagueOfLegendsActivity), current = listOf(dota)),
        )

        verifySequence {
            gameTimer.endLogging(userId, guildA, any())
            gameTimer.beginLogging(userId, guildA, match { it.gameName == "Dota 2" })
        }
    }

    @Test
    fun `A game with no earlier presence ends any open session before beginning`() = runBlocking {
        acceptAllLogging()

        gameTimerTracker.processEvent(presenceEvent(old = null, current = listOf(dota)))

        verifySequence {
            gameTimer.endLogging(userId, guildA, any())
            gameTimer.beginLogging(userId, guildA, match { it.gameName == "Dota 2" })
        }
    }

    @Test
    fun `Activities other than games never begin logging`() = runBlocking {
        acceptAllLogging()
        val others =
            listOf(
                spotify,
                mockActivity(ActivityType.Streaming, "Twitch"),
                mockActivity(ActivityType.Watching, "YouTube"),
                mockActivity(ActivityType.Custom, "Custom Status"),
                mockActivity(ActivityType.Competing, "Tournament"),
            )

        gameTimerTracker.processEvent(presenceEvent(old = listOf(), current = others))

        verify(exactly = 0) { gameTimer.beginLogging(any(), any(), any()) }
    }

    @Test
    fun `The first game is used when there are several activities`() = runBlocking {
        acceptAllLogging()

        gameTimerTracker.processEvent(
            presenceEvent(old = listOf(), current = listOf(spotify, dota, leagueOfLegendsActivity)),
        )

        verify(exactly = 1) {
            gameTimer.beginLogging(any(), any(), match { it.gameName == "Dota 2" })
        }
        verify(exactly = 1) { gameTimer.beginLogging(any(), any(), any()) }
    }

    @Test
    fun `The same update from a second guild is passed on with that guild's id`() = runBlocking {
        acceptAllLogging()

        gameTimerTracker.processEvent(presenceEvent(listOf(), listOf(dota), guildAId))
        gameTimerTracker.processEvent(presenceEvent(listOf(), listOf(dota), guildBId))

        // TimerService relies on the guild id to reject the second guild's calls.
        verifySequence {
            gameTimer.endLogging(userId, guildA, any())
            gameTimer.beginLogging(userId, guildA, any())
            gameTimer.endLogging(userId, guildB, any())
            gameTimer.beginLogging(userId, guildB, any())
        }
    }

    @Test
    fun `A user who opts in while playing is logged from their next presence update`() =
        runBlocking {
            acceptAllLogging()
            every { userTracker.userIsBeingTracked(userId) } returnsMany listOf(false, true)

            // The game starts before the user opts in.
            gameTimerTracker.processEvent(presenceEvent(old = listOf(), current = listOf(dota)))
            verify { gameTimer wasNot called }

            // The next update begins the session even though the game itself hasn't changed.
            gameTimerTracker.processEvent(presenceEvent(old = listOf(dota), current = listOf(dota)))
            verify(exactly = 1) {
                gameTimer.beginLogging(userId, guildA, match { it.gameName == "Dota 2" })
            }
            confirmVerified(gameTimer)
        }

    @Test
    fun `On startup only tracked members who are playing begin logging`() = runBlocking {
        acceptAllLogging()
        every { userTracker.userIsBeingTracked("4") } returns false

        gameTimerTracker.initialize(
            readyEvent(
                mockGuild(
                    guildA,
                    mockMember("1", listOf(spotify, dota, leagueOfLegendsActivity)),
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
                match { it.userId == "1" && it.gameName == "Dota 2" },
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
