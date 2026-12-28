package com.lurkerbot.web

import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import com.google.common.truth.Truth.assertThat
import com.lurkerbot.core.currentlyPlaying.CurrentlyPlaying
import com.lurkerbot.core.discordUser.UserInDiscord
import com.lurkerbot.core.discordUser.UserService
import com.lurkerbot.core.error.SeveralUsersFound
import com.lurkerbot.core.error.UserNotFound
import com.lurkerbot.core.gameTime.GameTimeService
import com.lurkerbot.core.gameTime.TimeRecord
import com.lurkerbot.core.gameTime.TimeSummaryService
import com.lurkerbot.core.page.PageService
import com.lurkerbot.core.response.GameTimeDetailedSum
import com.lurkerbot.core.response.GameTimeSum
import com.lurkerbot.core.response.RecentlyPlayed
import com.lurkerbot.core.response.TimeGraphData
import com.lurkerbot.core.response.UserTimeStats
import com.lurkerbot.core.response.UserTimeStatsByGame
import com.lurkerbot.web.plugins.configureRouting
import com.lurkerbot.web.plugins.configureSerialization
import com.lurkerbot.web.plugins.configureTemplating
import com.lurkerbot.web.routes.configurePagesResource
import com.lurkerbot.web.routes.configureSiteStatisticsResource
import com.lurkerbot.web.routes.configureUserResource
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import java.time.LocalDateTime
import java.util.Locale
import org.junit.After
import org.junit.Before
import org.junit.Test

class RoutesTest {
    private val pageService = mockk<PageService>()
    private val gameTimeService = mockk<GameTimeService>()
    private val timeSummaryService = mockk<TimeSummaryService>()
    private val userService = mockk<UserService>()

    private val user = UserInDiscord(discriminator = "0042", userId = "1234", username = "lurker")
    private val gameTimeSum =
        GameTimeSum("Dota 2", kotlinx.datetime.LocalDateTime(2022, 1, 2, 3, 4, 5), 1.5)
    private val gameTimeSumJson =
        """[{"gameName":"Dota 2","date":"2022-01-02T03:04:05","time":1.5}]"""

    private val originalLocale = Locale.getDefault()

    @Before
    fun setup() {
        // The templates format numbers for the default locale.
        Locale.setDefault(Locale.US)
    }

    @After
    fun teardown() {
        Locale.setDefault(originalLocale)
    }

    /** Runs the real plugins and routes, without the module that connects to MongoDB. */
    private fun testRoutes(block: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        environment { config = MapApplicationConfig() }
        application {
            configureRouting()
            configureTemplating()
            configureSerialization()
            configurePagesResource(pageService, userService)
            configureUserResource(gameTimeService, userService)
            configureSiteStatisticsResource(timeSummaryService)
        }
        block()
    }

    /** Checks that a route asked for the last two weeks while [request] was running. */
    private suspend fun assertLastTwoWeeks(from: () -> LocalDateTime, request: suspend () -> Unit) {
        val before = LocalDateTime.now().minusWeeks(2)
        request()
        val after = LocalDateTime.now().minusWeeks(2)

        assertThat(from()).isAtLeast(before)
        assertThat(from()).isAtMost(after)
    }

    private suspend fun assertHtml(response: HttpResponse, vararg expected: String) {
        assertThat(response.status).isEqualTo(HttpStatusCode.OK)
        assertThat(response.contentType()?.withoutParameters()).isEqualTo(ContentType.Text.Html)
        val body = response.bodyAsText()
        expected.forEach { assertThat(body).contains(it) }
    }

    private fun tableCells(html: String): List<String> =
        Regex("<td>(.*?)</td>").findAll(html).map { it.groupValues[1] }.toList()

    /** The page's script blocks without whitespace, up to the end of the named chart's data. */
    private fun chartData(html: String, name: String): String =
        html.replace(Regex("\\s"), "").substringAfter("const${name}={").substringBefore("const")

    private suspend fun assertJson(response: HttpResponse, expected: String) {
        assertThat(response.status).isEqualTo(HttpStatusCode.OK)
        assertThat(response.contentType()?.withoutParameters())
            .isEqualTo(ContentType.Application.Json)
        assertThat(response.bodyAsText()).isEqualTo(expected)
    }

    @Test
    fun `The home page renders`() = testRoutes {
        assertHtml(
            client.get("/"),
            "<title>Lurker</title>",
            "Track time played in a game and see stats.",
        )
    }

    @Test
    fun `Searching for a user goes to their page`() = testRoutes {
        every { userService.getUserByName("Lurker#0042") } returns Ok(user)
        val client = createClient { followRedirects = false }

        val response = client.get("/search?username=Lurker%230042")

        assertThat(response.status).isEqualTo(HttpStatusCode.Found)
        assertThat(response.headers[HttpHeaders.Location]).isEqualTo("/user/1234")
    }

    @Test
    fun `A search without a single result says why and keeps what was typed`() = testRoutes {
        every { userService.getUserByName("nobody") } returns Err(UserNotFound)
        every { userService.getUserByName("lurker") } returns
            Err(SeveralUsersFound(listOf(user, user.copy(userId = "5678"))))

        val notFound = client.get("/search?username=nobody")
        assertThat(notFound.status).isEqualTo(HttpStatusCode.NotFound)
        assertThat(notFound.bodyAsText()).contains("No tracked user has this name.")
        assertThat(notFound.bodyAsText()).contains("value=\"nobody\"")

        val several = client.get("/search?username=lurker")
        assertThat(several.status).isEqualTo(HttpStatusCode.NotFound)
        assertThat(several.bodyAsText()).contains("Several users have this name")
        assertThat(several.bodyAsText()).contains("""<a href="/user/1234">lurker#0042</a>""")
        assertThat(several.bodyAsText()).contains("""<a href="/user/5678">lurker#0042</a>""")
        assertThat(several.bodyAsText()).doesNotContain("No tracked user has this name.")
    }

    @Test
    fun `What was typed can't add markup to the page`() = testRoutes {
        every { userService.getUserByName(any()) } returns Err(UserNotFound)

        val body = client.get("/search?username=%22%3E%3Cb%3Ehi").bodyAsText()

        assertThat(body).contains("No tracked user has this name.")
        assertThat(body).doesNotContain("<b>hi")
        assertThat(body).doesNotContain("value=\"\">")
    }

    @Test
    fun `The suggestions endpoint returns only names`() = testRoutes {
        every { userService.suggestUsers("lu") } returns
            listOf(user, UserInDiscord(discriminator = "0", userId = "5678", username = "lurky"))
        every { userService.suggestUsers("same") } returns listOf(user, user.copy(userId = "5678"))
        every { userService.suggestUsers("") } returns emptyList()

        assertJson(client.get("/api/users?query=lu"), """["lurker#0042","lurky"]""")
        assertJson(client.get("/api/users?query=same"), """["lurker#0042"]""")
        assertJson(client.get("/api/users"), "[]")
    }

    @Test
    fun `The user page shows their totals, recent sessions and current game`() = testRoutes {
        val now = LocalDateTime.now()
        val current =
            CurrentlyPlaying.from(
                TimeRecord(now, now, "Chess", "1234", null, "Endgame", null, null),
                serverId = "server",
            )
        val recent =
            RecentlyPlayed("Factorio", "Nauvis", "Building", "Small", "Large", 2.25, "3 hour(s)")
        every { pageService.getUserTimeStatsByDiscordId("1234", any()) } returns
            Ok(UserTimeStats.of(user, listOf(gameTimeSum), listOf(recent), current))

        val response = client.get("/user/1234")

        assertHtml(
            response,
            "<title>Lurker</title>",
            "lurker#0042",
            "Currently playing Chess, Endgame",
            """<a href="/user/1234/Dota 2">Dota 2</a>""",
            "<td>1.5</td>",
        )
        assertThat(tableCells(response.bodyAsText()))
            .containsAtLeast(
                "Factorio",
                "Building",
                "Nauvis",
                "Large",
                "Small",
                "2.25 hours",
                "3 hour(s)",
            )
            .inOrder()
    }

    @Test
    fun `The user page leaves out the current game when there isn't one`() = testRoutes {
        every { pageService.getUserTimeStatsByDiscordId("1234", any()) } returns
            Ok(UserTimeStats.of(user, emptyList(), emptyList(), null))

        val response = client.get("/user/1234")

        assertHtml(response, "lurker#0042")
        assertThat(response.bodyAsText()).doesNotContain("Currently playing")
    }

    @Test
    fun `The user's game page shows time by detail and the graph data`() = testRoutes {
        val detail = TimeGraphData.of("DetailGraph", 1.25)
        val state = TimeGraphData.of("StateGraph", 2.25)
        val small = TimeGraphData.of("SmallGraph", 3.25)
        val large = TimeGraphData.of("LargeGraph", 4.25)
        every { pageService.getTimesForDiscordUserByIdAndGame("1234", "Dota 2", any()) } returns
            Ok(
                UserTimeStatsByGame.of(
                    userInfo = user,
                    gameName = "Dota 2",
                    gameTime = listOf(GameTimeDetailedSum(1.5, "Playing", "Ranked", "Axe", "lv7")),
                    byGameDetail = listOf(detail),
                    byGameState = listOf(state),
                    bySmallAsset = listOf(small),
                    byLargeAsset = listOf(large),
                ),
            )

        val response = client.get("/user/1234/Dota%202")

        assertHtml(
            response,
            "lurker#0042",
            """<td data-label="detail">Ranked</td>""",
            """<td data-label="state">Playing</td>""",
            """<td data-label="large-asset-text">lv7</td>""",
            """<td data-label="small-asset-text">Axe</td>""",
            """<td data-label="time-played">1.5</td>""",
        )
        val charts =
            mapOf(
                "gameDetailsData" to detail,
                "gameStateData" to state,
                "smallAssetData" to small,
                "largeAssetData" to large,
            )
        charts.forEach { (name, expected) ->
            val chart = chartData(response.bodyAsText(), name)
            assertThat(chart).startsWith("labels:[`${expected.name}`,]")
            assertThat(chart).contains(",data:[`${expected.time}`,]")
            assertThat(chart).contains("backgroundColor:[`${expected.colorHex}`,]")
            assertThat(chart).contains("borderColor:[`${expected.colorHex}`,]")
        }

        val script = response.bodyAsText().replace(Regex("\\s"), "")
        assertThat(script).contains("gameStateConfig={...baseConfig,data:gameStateData}")
        assertThat(script).contains("gameDetailConfig={...baseConfig,data:gameDetailsData}")
        assertThat(script).contains("smallAssetConfig={...baseConfig,data:smallAssetData}")
        assertThat(script).contains("largeAssetConfig={...baseConfig,data:largeAssetData}")
    }

    @Test
    fun `Pages for an unknown user are not found`() = testRoutes {
        every { pageService.getUserTimeStatsByDiscordId("1234", any()) } returns Err(UserNotFound)
        every { pageService.getTimesForDiscordUserByIdAndGame("1234", "Dota 2", any()) } returns
            Err(UserNotFound)

        assertThat(client.get("/user/1234").status).isEqualTo(HttpStatusCode.NotFound)
        assertThat(client.get("/user/1234/Dota%202").status).isEqualTo(HttpStatusCode.NotFound)
    }

    @Test
    fun `Pages cover the last two weeks unless all time is asked for`() = testRoutes {
        val userFrom = slot<LocalDateTime>()
        val gameFrom = slot<LocalDateTime>()
        every { pageService.getUserTimeStatsByDiscordId(any(), capture(userFrom)) } returns
            Err(UserNotFound)
        every {
            pageService.getTimesForDiscordUserByIdAndGame(any(), any(), capture(gameFrom))
        } returns Err(UserNotFound)

        assertLastTwoWeeks(userFrom::captured) { client.get("/user/1234") }
        assertLastTwoWeeks(userFrom::captured) { client.get("/user/1234?from=2weeks") }
        assertLastTwoWeeks(gameFrom::captured) { client.get("/user/1234/Dota%202") }
        assertLastTwoWeeks(gameFrom::captured) { client.get("/user/1234/Dota%202?from=2weeks") }

        val allTime = LocalDateTime.of(0, 1, 1, 0, 0, 0)
        client.get("/user/1234?from=all")
        assertThat(userFrom.captured).isEqualTo(allTime)
        client.get("/user/1234/Dota%202?from=all")
        assertThat(gameFrom.captured).isEqualTo(allTime)
    }

    @Test
    fun `The user endpoint returns totals per game for the last two weeks`() = testRoutes {
        val from = slot<LocalDateTime>()
        every { gameTimeService.getTimesForDiscordUserById("1234", capture(from)) } returns
            listOf(gameTimeSum)

        assertLastTwoWeeks(from::captured) {
            assertJson(client.get("/api/user/1234"), gameTimeSumJson)
        }
    }

    @Test
    fun `The user's game endpoint queries once for the last two weeks`() = testRoutes {
        val from = slot<LocalDateTime>()
        every {
            gameTimeService.getTimesForDiscordUserByIdAndGame("1234", "Dota 2", capture(from))
        } returns listOf(GameTimeDetailedSum(1.5, "Playing", null, "Axe", null))

        assertLastTwoWeeks(from::captured) {
            assertJson(
                client.get("/api/user/1234/Dota%202"),
                """[{"time":1.5,"state":"Playing","detail":null,"smallAsset":"Axe","largeAsset":null}]""",
            )
        }
        verify(exactly = 1) {
            gameTimeService.getTimesForDiscordUserByIdAndGame(any(), any(), any())
        }
    }

    @Test
    fun `The past week endpoint returns totals per game and day`() = testRoutes {
        every { timeSummaryService.getAllTimesFromPastWeek() } returns listOf(gameTimeSum)

        assertJson(client.get("/api/past-week"), gameTimeSumJson)
    }

    @Test
    fun `An unexpected error is a server error with its message`() = testRoutes {
        every { timeSummaryService.getAllTimesFromPastWeek() } throws
            IllegalStateException("database is down")

        val response = client.get("/api/past-week")

        assertThat(response.status).isEqualTo(HttpStatusCode.InternalServerError)
        assertThat(response.bodyAsText()).isEqualTo("database is down")
    }

    @Test
    fun `A bad request isn't a server error and doesn't return the message`() = testRoutes {
        // Ktor throws this for a malformed URL, which the test client can't send
        every { timeSummaryService.getAllTimesFromPastWeek() } throws
            BadRequestException("Url decode failed")

        val response = client.get("/api/past-week")

        assertThat(response.status).isEqualTo(HttpStatusCode.BadRequest)
        assertThat(response.bodyAsText()).isEmpty()
    }
}
