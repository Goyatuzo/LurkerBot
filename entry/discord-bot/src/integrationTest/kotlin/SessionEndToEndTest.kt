package com.lurkerbot

import com.google.common.truth.Truth.assertThat
import com.lurkerbot.core.gameTime.TimerService
import com.lurkerbot.dependencies.PlydDependencies
import com.lurkerbot.discordUser.UserTracker
import com.lurkerbot.discordUser.toUserInDiscord
import com.lurkerbot.gameTime.GameTimeTracker
import com.lurkerbot.mongodb.MongoIntegrationTest
import com.lurkerbot.web.configureWebApp
import dev.kord.common.entity.ActivityType
import dev.kord.common.entity.Snowflake
import dev.kord.core.entity.Activity
import dev.kord.core.entity.User
import dev.kord.core.event.user.PresenceUpdateEvent
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test

/** Runs the bot's and the web app's real code against one database. Only Discord is faked. */
class SessionEndToEndTest : MongoIntegrationTest() {
    private val dependencies = PlydDependencies(connectionString)
    private val userTracker = UserTracker(dependencies.userRepository)
    private val gameTimeTracker =
        GameTimeTracker(
            TimerService(dependencies.timerRepository, dependencies.currentlyPlayingService),
            userTracker,
        )

    private val start = LocalDateTime.of(2022, 1, 1, 12, 0)

    private val drafting = game("Drafting")
    private val playing = game("Playing")

    private val user =
        mockk<User> {
            every { id } returns Snowflake("1234")
            every { username } returns "lurker"
            every { discriminator } returns "0042"
            every { isBot } returns false
        }

    private val originalLocale = Locale.getDefault()

    @Before
    fun setup() {
        // The web app's templates format numbers for the default locale.
        Locale.setDefault(Locale.US)
        mockkStatic(LocalDateTime::class)
        setTime(start)
        userTracker.addUser(user.toUserInDiscord())
    }

    @After
    fun teardown() {
        unmockkStatic(LocalDateTime::class)
        Locale.setDefault(originalLocale)
    }

    private fun setTime(now: LocalDateTime) {
        every { LocalDateTime.now() } returns now
    }

    private fun game(state: String): Activity = mockk {
        every { type } returns ActivityType.Game
        every { name } returns "Dota 2"
        every { details } returns "Ranked"
        every { this@mockk.state } returns state
        every { assets.largeText } returns "Radiant"
        every { assets.smallText } returns null
    }

    /** Discord sends the same change once for each [guilds] entry, in no particular order. */
    private fun presenceChanges(old: Activity?, new: Activity?, vararg guilds: String) =
        runBlocking {
            guilds.forEach { guild ->
                val event = mockk<PresenceUpdateEvent>()
                every { event.user.id } returns Snowflake("1234")
                coEvery { event.getUser() } returns user
                every { event.guildId } returns Snowflake(guild)
                every { event.old?.activities } returns listOfNotNull(old)
                every { event.presence.activities } returns listOfNotNull(new)
                gameTimeTracker.processEvent(event)
            }
        }

    /** Drafts for one hour and plays for two. */
    private fun playSession(vararg guilds: String) {
        presenceChanges(null, drafting, *guilds)
        setTime(start.plusHours(1))
        presenceChanges(drafting, playing, *guilds)
        setTime(start.plusHours(3))
        presenceChanges(playing, null, *guilds)
    }

    private fun assertSessionStoredOnce() {
        fun document(state: String, begin: LocalDateTime, end: LocalDateTime) =
            mapOf(
                "userId" to "1234",
                "gameName" to "Dota 2",
                "gameDetail" to "Ranked",
                "gameState" to state,
                "largeAssetText" to "Radiant",
                "smallAssetText" to null,
                "sessionBegin" to Date.from(begin.toInstant(ZoneOffset.UTC)),
                "sessionEnd" to Date.from(end.toInstant(ZoneOffset.UTC)),
            )

        assertThat(rawCollection("game_time").find().map { it.filterKeys { key -> key != "_id" } })
            .containsExactly(
                document("Drafting", start, start.plusHours(1)),
                document("Playing", start.plusHours(1), start.plusHours(3)),
            )
        assertThat(rawCollection("currently_playing").countDocuments()).isEqualTo(0)
    }

    private fun testWebApp(block: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        environment { config = MapApplicationConfig() }
        application { configureWebApp(dependencies) }
        block()
    }

    @Test
    fun `Playing, changing state and stopping stores one record per state`() {
        playSession("1")

        assertSessionStoredOnce()
    }

    @Test
    fun `A session reported by two guilds is stored once`() {
        playSession("1", "2")

        assertSessionStoredOnce()
    }

    @Test
    fun `A session is stored once when the guilds report in a different order each time`() {
        presenceChanges(null, drafting, "1", "2")
        setTime(start.plusHours(1))
        presenceChanges(drafting, playing, "2", "1")
        setTime(start.plusHours(3))
        presenceChanges(playing, null, "2", "1")

        assertSessionStoredOnce()
    }

    @Test
    fun `A guild that reports late doesn't split or shorten the session`() {
        presenceChanges(null, drafting, "1")
        setTime(start.plusMinutes(1))
        presenceChanges(null, drafting, "2")

        setTime(start.plusHours(1))
        presenceChanges(drafting, playing, "1")
        setTime(start.plusMinutes(61))
        presenceChanges(drafting, playing, "2")

        setTime(start.plusHours(3))
        presenceChanges(playing, null, "1")
        setTime(start.plusMinutes(181))
        presenceChanges(playing, null, "2")

        assertSessionStoredOnce()
    }

    @Test
    fun `The web app shows the game being played`() = testWebApp {
        presenceChanges(null, drafting, "1")
        assertThat(client.get("/user/1234").bodyAsText())
            .contains("Currently playing Dota 2, Drafting")

        setTime(start.plusHours(1))
        presenceChanges(drafting, null, "1")
        assertThat(client.get("/user/1234").bodyAsText()).doesNotContain("Currently playing")
    }

    @Test
    fun `The web app shows a finished session on its pages and endpoints`() = testWebApp {
        playSession("1", "2")
        setTime(start.plusDays(1))

        val userPage = client.get("/user/1234").bodyAsText()
        assertThat(userPage).contains("lurker#0042")
        assertThat(userPage).contains("<td>3</td>")
        assertThat(userPage).contains("<td>2 hours</td>")
        assertThat(userPage).contains("<td>21 hour(s)</td>")

        val gamePage = client.get("/user/1234/Dota%202").bodyAsText()
        assertThat(gamePage).contains("""<td data-label="state">Drafting</td>""")
        assertThat(gamePage).contains("""<td data-label="time-played">2</td>""")

        assertThat(client.get("/api/user/1234").bodyAsText())
            .isEqualTo("""[{"gameName":"Dota 2","date":"2022-01-01T13:00","time":3.0}]""")
        assertThat(client.get("/api/user/1234/Dota%202").bodyAsText())
            .isEqualTo(
                "[" +
                    """{"time":2.0,"state":"Playing","detail":"Ranked","smallAsset":null,"largeAsset":"Radiant"},""" +
                    """{"time":1.0,"state":"Drafting","detail":"Ranked","smallAsset":null,"largeAsset":"Radiant"}""" +
                    "]",
            )
        assertThat(client.get("/api/past-week").bodyAsText())
            .isEqualTo("""[{"gameName":"Dota 2","date":"2022-01-01T00:00","time":3.0}]""")
    }

    @Test
    fun `The web app finds a user by name`() = testWebApp {
        assertThat(client.get("/api/users?query=LUR").bodyAsText()).isEqualTo("[\"lurker#0042\"]")
        assertThat(client.get("/search?username=Lurker").bodyAsText()).contains("lurker#0042")
        assertThat(client.get("/search?username=lurk").status).isEqualTo(HttpStatusCode.NotFound)
    }

    @Test
    fun `The web app has no page for a user who never opted in`() = testWebApp {
        assertThat(client.get("/user/5678").status).isEqualTo(HttpStatusCode.NotFound)
    }
}
