package com.lurkerbot

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.lurkerbot.ChannelKind.TEXT
import com.lurkerbot.ChannelKind.VOICE
import com.lurkerbot.core.discordUser.UserInDiscord
import com.lurkerbot.dependencies.PlydDependencies
import com.lurkerbot.mongodb.MongoIntegrationTest
import dev.kord.core.Kord
import dev.kord.core.event.Event
import dev.kord.core.event.UnknownEvent
import dev.kord.core.event.message.MessageCreateEvent
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Date
import kotlin.random.Random
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.bson.Document
import org.junit.After
import org.junit.Before
import org.junit.Test

/**
 * Runs the whole bot, with the real Kord, against [FakeDiscord]. It takes the place of trying the
 * bot out on Discord, as far as what Discord sends is documented.
 */
class DiscordEndToEndTest : MongoIntegrationTest() {
    private val dependencies = sharedDependencies(connectionString)

    private val start = LocalDateTime.of(2022, 1, 1, 12, 0)

    /** The bot's clock. Only change it when the bot is idle, which it is after [Trial.settle]. */
    @Volatile private var now = start

    @Before
    fun setup() {
        mockkStatic(LocalDateTime::class)
        every { LocalDateTime.now() } answers { now }
    }

    @After
    fun teardown() {
        unmockkStatic(LocalDateTime::class)
    }

    @Test
    fun `The bot asks for presences and for no other privileged data`() = withBot {
        val intents = identify.text("intents").toInt()
        val privileged = (1 shl 1) or (1 shl 8) or (1 shl 15) // Members, presences, messages

        assertThat(intents and privileged).isEqualTo(1 shl 8)
    }

    @Test
    fun `Commands replace the old ones and are registered in each server`() = withBot {
        assertThat(discord.commandNames(GLOBAL)).isEmpty()
        assertThat(discord.commandNames(SERVER_A)).containsExactly("add-me", "remove-me")
        assertThat(discord.commandNames(SERVER_B)).containsExactly("add-me", "remove-me")
    }

    @Test
    fun `Commands replace the old ones and are registered globally in production`() =
        withBot(mapOf("env" to "PRODUCTION")) {
            assertThat(discord.commandNames(GLOBAL)).containsExactly("add-me", "remove-me")
            assertThat(discord.commandNames(SERVER_A)).isEmpty()
            assertThat(discord.commandNames(SERVER_B)).isEmpty()
        }

    @Test
    fun `Commands are answered privately in a text channel`() = withBot {
        loadServers()

        assertCommandsWorkIn(channel(TEXT))
    }

    @Test
    fun `Commands are answered privately in the chat of a voice channel`() = withBot {
        loadServers()

        assertCommandsWorkIn(channel(VOICE))
    }

    @Test
    fun `Commands are answered in channels whose application ID is null`() = withBot {
        loadServers()

        assertCommandsWorkIn(channel(TEXT, nullApplicationId = true))
        assertCommandsWorkIn(channel(VOICE, nullApplicationId = true))
    }

    /** The bot doesn't use messages, but one that Kord can't read fills the log with an error. */
    @Test
    fun `Messages that mention someone can be read`() = withBot {
        loadServers()

        val message =
            awaitEvent<MessageCreateEvent> {
                discord.sendEvent("MESSAGE_CREATE", messageMentioning(USER, author = STRANGER))
            }

        val mention = message.message.data.mentions.single()
        assertThat(mention.toString()).isEqualTo(USER)
    }

    @Test
    fun `A game in progress at startup is recorded from then on`() {
        assertGameInProgressIsRecorded(channel(VOICE))
    }

    @Test
    fun `A game in progress is recorded in a server with a null application ID`() {
        assertGameInProgressIsRecorded(channel(VOICE, nullApplicationId = true))
    }

    @Test
    fun `Each state of a game is recorded once although two servers report it`() = withBot {
        loadServers()
        runCommand("add-me")

        reportPresence(game("Dota 2", "Drafting"))
        now = start.plusHours(1)
        // The same game, so the session goes on.
        reportPresence(CUSTOM_STATUS, game("Dota 2", "Drafting"))
        now = start.plusHours(2)
        reportPresence(
            CUSTOM_STATUS,
            game("Dota 2", "Playing"),
            servers = listOf(SERVER_B, SERVER_A),
        )
        now = start.plusHours(4)
        reportPresence(CUSTOM_STATUS)

        assertRecorded(
            record("Drafting", start, start.plusHours(2)),
            record("Playing", start.plusHours(2), start.plusHours(4)),
        )
    }

    @Test
    fun `Nothing is recorded after opting out`() = withBot {
        loadServers()
        runCommand("add-me")
        reportPresence(game("Dota 2", "Drafting"))
        now = start.plusHours(1)
        reportPresence(game("Dota 2", "Playing"))
        now = start.plusHours(2)

        runCommand("remove-me")
        now = start.plusHours(3)
        reportPresence(game("Dota 2", "Drafting"))
        now = start.plusHours(4)
        reportPresence()

        assertRecorded(record("Drafting", start, start.plusHours(1)))
    }

    @Test
    fun `Recording goes on when the bot resumes its session after a reconnect`() = withBot {
        loadServers()
        runCommand("add-me")
        reportPresence(game("Dota 2", "Drafting"))
        now = start.plusHours(1)

        discord.requestReconnect()
        // Happens while the bot is away, so it only hears about it once it is back.
        discord.sendEvent(
            "PRESENCE_UPDATE",
            presence(USER, SERVER_A, game("Dota 2", "Playing")),
        )
        waitFor("the bot to resume its session") { discord.resumes.receive() }
        settle()
        now = start.plusHours(3)
        reportPresence()

        assertRecorded(
            record("Drafting", start, start.plusHours(1)),
            record("Playing", start.plusHours(1), start.plusHours(3)),
        )
        assertCommandsWorkIn(channel(VOICE, nullApplicationId = true))
    }

    /** Takes five seconds, because Kord waits that long between two sessions. */
    @Test
    fun `A game goes on being recorded when the bot has to start a new session`() = withBot {
        loadServers()
        runCommand("add-me")
        reportPresence(game("Dota 2", "Drafting"))
        now = start.plusHours(1)

        discord.requestReconnect(sessionIsLost = true)
        waitFor("the bot to start a new session") { discord.identifies.receive() }
        loadServers(channel(VOICE, nullApplicationId = true), game("Dota 2", "Drafting"))
        now = start.plusHours(2)
        reportPresence(game("Dota 2", "Playing"))

        assertThat(finishedSessions())
            .containsExactly(record("Drafting", start, start.plusHours(2)))
    }

    @Test
    fun `Changes in quick succession are recorded in order and only once`() = withBot {
        loadServers()
        runCommand("add-me")
        reportPresence(game("Dota 2", "Drafting"))
        now = start.plusHours(1)

        val states = List(20) { "State $it" }
        reportBurst(states, Random(1))
        settle()
        now = start.plusHours(2)
        reportPresence()

        assertRecorded(
            record("Drafting", start, start.plusHours(1)),
            record(states.last(), start.plusHours(1), start.plusHours(2)),
        )
    }

    @Test
    fun `A game that begins while the bot starts is recorded from when it began`() {
        dependencies.userRepository.saveUserInDiscord(UserInDiscord("0", USER, "lurker"))

        withBot {
            loadServers {
                now = start.plusHours(1)
                listOf(SERVER_A, SERVER_B).forEach {
                    discord.sendEvent(
                        "PRESENCE_UPDATE",
                        presence(USER, it, game("Dota 2", "Drafting")),
                    )
                }
                // Plenty of time to handle it, but it has to wait for its turn
                delay(300)
                assertThat(rawCollection("currently_playing").countDocuments()).isEqualTo(0)
                now = start.plusHours(2)
            }
            now = start.plusHours(3)
            reportPresence()

            assertRecorded(record("Drafting", start.plusHours(1), start.plusHours(3)))
        }
    }

    /**
     * Makes up what users and the bot do, and compares what is recorded with [ExpectedRecords].
     * Each run tries something new. To repeat one that failed, use the seed in its message.
     *
     * The clock only moves between steps, and a command never overlaps a presence update.
     */
    @Test
    fun `Made-up histories are recorded the way they were played`() {
        repeat(8) { assertHistoryIsRecorded(seed = Random.nextInt()) }
    }

    private fun assertHistoryIsRecorded(seed: Int) {
        val random = Random(seed)
        val expected = ExpectedRecords(start)
        val history = mutableListOf<Any>()
        emptyDatabase()
        now = start

        repeat(3) {
            history += "The bot starts"
            withBot {
                loadServers(game = expected.state?.let { game("Dota 2", it) })
                expected.restart()
                assertMatches(expected, seed, history)

                random.nextSteps(15).forEach { step ->
                    history += step
                    perform(step, random)
                    expected.apply(step)
                    now = expected.now
                    assertMatches(expected, seed, history)
                }
            }
        }
    }

    private suspend fun Trial.perform(step: Step, random: Random) {
        when (step) {
            is Step.Wait -> {}
            is Step.Play -> reportBurst(step.states, random)
            is Step.PlayWhileDisconnected -> {
                discord.requestReconnect()
                reportBurst(step.states, random)
                waitFor("the bot to resume its session") { discord.resumes.receive() }
            }
            Step.OptIn -> runCommand("add-me")
            Step.OptOut -> runCommand("remove-me")
        }
        settle()
    }

    private fun assertMatches(expected: ExpectedRecords, seed: Int, history: List<Any>) {
        val message = "seed $seed after:\n${history.joinToString("\n")}\n"
        assertWithMessage("Finished sessions with $message")
            .that(finishedSessions())
            .containsExactlyElementsIn(
                expected.finished.map { record(it.state, it.begin, it.end!!) },
            )
        assertWithMessage("Open session with $message")
            .that(
                rawCollection("currently_playing")
                    .find()
                    .map { listOf(it["userId"], it["gameState"], it["sessionBegin"]) }
                    .toList(),
            )
            .containsExactlyElementsIn(
                listOfNotNull(expected.open).map {
                    listOf(USER, it.state, Date.from(it.begin.toInstant(ZoneOffset.UTC)))
                },
            )
    }

    private fun assertGameInProgressIsRecorded(channelInServer: String) {
        dependencies.userRepository.saveUserInDiscord(UserInDiscord("0", USER, "lurker"))
        // Left behind by a bot that was stopped a day ago.
        rawCollection("currently_playing")
            .insertOne(
                Document("userId", USER)
                    .append("serverId", SERVER_A)
                    .append("gameName", "Dota 2")
                    .append(
                        "sessionBegin",
                        Date.from(start.minusDays(1).toInstant(ZoneOffset.UTC)),
                    ),
            )

        withBot {
            loadServers(channelInServer, game("Dota 2", "Drafting"))
            now = start.plusHours(1)
            reportPresence()

            assertRecorded(record("Drafting", start, start.plusHours(1)))
        }
    }

    private suspend fun Trial.assertCommandsWorkIn(channel: String) {
        assertThat(runCommand("add-me", channel)).isEqualTo("You are now tracked as **user$USER**")
        assertThat(rawCollection("discord_db_user").find().map { it.getString("userId") })
            .containsExactly(USER)

        assertThat(runCommand("remove-me", channel)).contains("will not be recorded")
        assertThat(rawCollection("discord_db_user").countDocuments()).isEqualTo(0)
    }

    private fun record(state: String, begin: LocalDateTime, end: LocalDateTime) =
        mapOf(
            "userId" to USER,
            "gameName" to "Dota 2",
            "gameDetail" to "Ranked",
            "gameState" to state,
            "largeAssetText" to "Radiant",
            "smallAssetText" to null,
            "sessionBegin" to Date.from(begin.toInstant(ZoneOffset.UTC)),
            "sessionEnd" to Date.from(end.toInstant(ZoneOffset.UTC)),
        )

    private fun finishedSessions() =
        rawCollection("game_time").find().map { it.filterKeys { key -> key != "_id" } }.toList()

    private fun assertRecorded(vararg records: Map<String, Any?>) {
        assertThat(finishedSessions()).containsExactlyElementsIn(records)
        assertThat(rawCollection("currently_playing").countDocuments()).isEqualTo(0)
    }

    /** Runs [block] when the bot has done everything it does before Discord sends it any events. */
    private fun withBot(
        environment: Map<String, String> = emptyMap(),
        block: suspend Trial.() -> Unit,
    ) = runBlocking {
        FakeDiscord().use { discord ->
            val kord = connectToDiscord(BOT_TOKEN, discord.httpClient)
            val bot = launch(Dispatchers.Default) { runBot(kord, dependencies, environment) }
            try {
                val identify = waitFor("the bot to log in") { discord.identifies.receive() }
                Trial(discord, kord, identify).block()
            } finally {
                kord.shutdown()
                bot.join()
                // So that no handler still writes to the database during the next test.
                kord.coroutineContext.job.join()
                // Kord's own copy of the client, without which the other can't let go of its
                // threads.
                kord.resources.httpClient.close()
            }
        }
    }

    /** A bot that is connected to [discord]. [identify] is what it logged in with. */
    private inner class Trial(
        val discord: FakeDiscord,
        val kord: Kord,
        val identify: JsonObject,
    ) {
        /** Kord's event listeners. Everything else it runs is the handling of one event. */
        private val listeners = kord.coroutineContext.job.children.toSet()

        /**
         * Loads both servers. In both, [USER] and someone who hasn't opted in play [game]. The bot
         * is still going through its servers during [whileBotStarts].
         */
        suspend fun loadServers(
            channel: String = channel(TEXT),
            game: String? = null,
            whileBotStarts: suspend () -> Unit = {},
        ) {
            val playing = if (game == null) emptyMap() else mapOf(USER to game, STRANGER to game)
            discord.startSession(
                listOf(SERVER_A, SERVER_B).associateWith { serverContents(it, channel, playing) },
            ) {
                awaitKord()
                whileBotStarts()
            }
            settle()
        }

        /** Discord reports a presence once for each server that the bot shares with the user. */
        suspend fun reportPresence(
            vararg activities: String,
            servers: List<String> = listOf(SERVER_A, SERVER_B),
        ) {
            servers.forEach { server ->
                listOf(USER, STRANGER).forEach {
                    discord.sendEvent("PRESENCE_UPDATE", presence(it, server, *activities))
                }
                settle()
            }
        }

        /** Reports all [states] at once. Each server's reports are in order, but not in step. */
        suspend fun reportBurst(states: List<String?>, random: Random) {
            val waiting = listOf(SERVER_A, SERVER_B).associateWith { ArrayDeque(states) }
            repeat(states.size * waiting.size) {
                val (server, reports) =
                    waiting.entries.filter { it.value.isNotEmpty() }.random(random)
                val activities = listOfNotNull(reports.removeFirst()?.let { game("Dota 2", it) })
                listOf(USER, STRANGER).forEach {
                    discord.sendEvent(
                        "PRESENCE_UPDATE",
                        presence(it, server, *activities.toTypedArray()),
                    )
                }
            }
        }

        /** Returns the text of the reply, which has to be one that only the user can see. */
        suspend fun runCommand(name: String, channel: String = channel(TEXT)): String {
            val id = newId()
            discord.sendEvent("INTERACTION_CREATE", commandInteraction(id, name, USER, channel))
            val reply = discord.awaitRequest("/interactions/$id/token$id/callback")!!

            assertThat(reply.text("type")).isEqualTo("4") // A message
            val message = reply.jsonObject.getValue("data")
            assertWithMessage("flags").that(message.text("flags")).isEqualTo("64") // Ephemeral
            return message.text("content")
        }

        /** Waits until the bot has handled every presence sent so far. */
        suspend fun settle() {
            // The bot handles presences in order, so it's done once it has recorded this one.
            val last = UserInDiscord("0", newId(), "last")
            dependencies.userRepository.saveUserInDiscord(last)
            discord.sendEvent(
                "PRESENCE_UPDATE",
                presence(last.userId, SERVER_A, game("Dota 2", "Playing")),
            )
            waitFor("the bot to handle all presences") {
                while (
                    dependencies.currentlyPlayingRepository.getByDiscordUserId(last.userId) == null
                ) {
                    delay(2)
                }
            }
            dependencies.currentlyPlayingRepository.removeByDiscordUserId(last.userId)
            dependencies.userRepository.removeUserInDiscord(last)
            waitFor("the bot's event handlers") {
                (kord.coroutineContext.job.children.toSet() - listeners).joinAll()
            }
        }

        /** Waits until Kord has read and cached everything sent so far, or failed to. */
        private suspend fun awaitKord() {
            val marker = "MARKER_${newId()}"
            awaitEvent<UnknownEvent>({ it.name == marker }) { discord.sendEvent(marker, "{}") }
        }

        /** Runs [send] and returns the first matching event that Kord makes of what it sent. */
        suspend inline fun <reified T : Event> awaitEvent(
            crossinline matches: (T) -> Boolean = { true },
            crossinline send: suspend () -> Unit,
        ): T = coroutineScope {
            val seen =
                async(start = CoroutineStart.UNDISPATCHED) {
                    kord.events.filterIsInstance<T>().first { matches(it) }
                }
            send()
            waitFor("Kord to read what was sent") { seen.await() }
        }
    }

    private companion object {
        const val USER = "1234"
        const val STRANGER = "5678"

        private var dependencies: PlydDependencies? = null

        /** Shared by all tests, because its database connections can't be closed. */
        fun sharedDependencies(connectionString: String): PlydDependencies =
            dependencies ?: PlydDependencies(connectionString).also { dependencies = it }
    }
}
