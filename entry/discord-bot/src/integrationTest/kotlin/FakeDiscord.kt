package com.lurkerbot

import dev.kord.common.annotation.KordInternal
import dev.kord.common.http.httpEngine
import io.ktor.client.HttpClient
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.URLProtocol
import io.ktor.http.isSecure
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.request.header
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

const val BOT_ID = "900000000000000001"
// Kord reads the bot's ID from the part before the dot.
const val BOT_TOKEN = "OTAwMDAwMDAwMDAwMDAwMDAx.fake.token"
const val SERVER_A = "700000000000000001"
const val SERVER_B = "700000000000000002"
const val GLOBAL = "global"

/** Long, because a wait only takes this long when a test fails. */
suspend fun <T> waitFor(what: String, block: suspend () -> T): T {
    try {
        return withTimeout(20.seconds) { block() }
    } catch (ex: TimeoutCancellationException) {
        throw AssertionError("Timed out waiting for $what", ex)
    }
}

/**
 * A stand-in for Discord's HTTP API and gateway, which runs on a free local port.
 *
 * What it sends was written by hand from Discord's documentation, not recorded from the real
 * Discord. So it shows that the bot and Kord handle what Discord documents, not what Discord really
 * sends. It has only what the bot uses, and doesn't enforce rate limits, permissions or the three
 * seconds that a command has to answer.
 */
class FakeDiscord : AutoCloseable {
    private data class Request(val path: String, val body: JsonElement?)

    private data class Command(val id: String, val name: String)

    /** Keys are server IDs or [GLOBAL]. The bot finds some commands from an earlier run. */
    private val commands =
        ConcurrentHashMap(
            mapOf(
                GLOBAL to listOf(Command("1", "old-global")),
                SERVER_A to listOf(Command("2", "old-in-a"), Command("3", "add-me")),
                SERVER_B to emptyList(),
            ),
        )
    private val lastCommandId = AtomicInteger(3)

    /** The payload of each request to start a session or to pick one up again. */
    val identifies = Channel<JsonObject>(Channel.UNLIMITED)
    val resumes = Channel<JsonObject>(Channel.UNLIMITED)

    private val requests = MutableStateFlow(emptyList<Request>())

    /** A lookup of a server that the bot is waiting for. */
    private class HeldLookup {
        val arrived = CompletableDeferred<Unit>()
        val released = CompletableDeferred<Unit>()
    }

    @Volatile private var heldLookup: HeldLookup? = null

    // The gateway session. Events are kept, so that they can be sent again after a reconnect.
    private val gatewayLock = Mutex()
    private var sessionNumber = 0
    private val events = mutableListOf<String>()
    private var connection: Connection? = null

    private val server =
        embeddedServer(Netty, port = 0, host = "127.0.0.1") {
                install(WebSockets)
                routing {
                    webSocket("/") { Connection(this).run() }
                    route("/api/v10/{...}") { handle { answer(call) } }
                }
            }
            .start()

    /** Sends everything meant for Discord to this server instead. */
    @OptIn(KordInternal::class)
    val httpClient: HttpClient = run {
        val port = runBlocking { server.engine.resolvedConnectors().first().port }
        HttpClient(httpEngine()) {
            install(
                createClientPlugin("ToFakeDiscord") {
                    onRequest { request, _ ->
                        request.headers.append(ORIGINAL_HOST, request.url.host)
                        check(request.url.protocol.isSecure()) { "Not encrypted: ${request.url}" }
                        request.url.protocol =
                            if (request.url.protocol == URLProtocol.WSS) URLProtocol.WS
                            else URLProtocol.HTTP
                        request.url.host = "127.0.0.1"
                        request.url.port = port
                    }
                },
            )
        }
    }

    override fun close() {
        httpClient.close()
        server.stop(0, 0)
    }

    fun commandNames(scope: String): List<String> = commands.getValue(scope).map { it.name }

    /** Waits for a request to [path], unless there already was one, and returns its body. */
    suspend fun awaitRequest(path: String): JsonElement? =
        waitFor("a request to $path") {
            requests.first { all -> all.any { it.path == path } }.first { it.path == path }.body
        }

    // HTTP API

    private suspend fun answer(call: ApplicationCall) {
        val path = call.request.path().removePrefix("/api/v10")
        val body = call.receiveText().takeIf { it.isNotEmpty() }?.let(Json::parseToJsonElement)
        val method = call.request.httpMethod
        requests.update { it + Request(path, body) }

        val segments = path.removePrefix("/").split("/")
        val isReply = segments.first() == "interactions"
        if (
            call.request.header(ORIGINAL_HOST) != "discord.com" ||
                !isReply && call.request.header(HttpHeaders.Authorization) != "Bot $BOT_TOKEN"
        ) {
            return call.error(HttpStatusCode.Unauthorized, "401: Unauthorized", 0)
        }

        when {
            path == "/gateway/bot" ->
                call.json(
                    """{"url":"wss://gateway.discord.gg","shards":1,"session_start_limit":
                    {"total":1000,"remaining":999,"reset_after":0,"max_concurrency":1}}""",
                )
            segments.first() == "applications" -> answerCommands(call, method, segments, body)
            path == "/users/@me/guilds" ->
                call.json(
                    listOf(SERVER_A, SERVER_B).joinToString(prefix = "[", postfix = "]") {
                        """{"id":"$it","name":"Server","icon":null,"owner":false,
                        "permissions":"0","features":[]}"""
                    },
                )
            segments.size == 2 && segments[0] == "users" -> call.json(user(segments[1]))
            segments.size == 2 && segments[0] == "guilds" -> {
                heldLookup?.let {
                    it.arrived.complete(Unit)
                    it.released.await()
                }
                call.json("{${serverFields(segments[1])}}")
            }
            // Listing members needs an intent that the bot doesn't ask for.
            segments.size == 3 && segments[0] == "guilds" && segments[2] == "members" ->
                call.error(HttpStatusCode.Forbidden, "Missing Access", 50001)
            isReply && segments.last() == "callback" -> call.respond(HttpStatusCode.NoContent)
            else -> call.error(HttpStatusCode.NotFound, "404: Not Found", 0)
        }
    }

    /** `/applications/{id}[/guilds/{id}]/commands[/{id}]` */
    private suspend fun answerCommands(
        call: ApplicationCall,
        method: HttpMethod,
        segments: List<String>,
        body: JsonElement?,
    ) {
        val scope = if (segments[2] == "guilds") segments[3] else GLOBAL
        val existing = commands.getValue(scope)
        when (method) {
            HttpMethod.Delete -> {
                commands[scope] = existing.filter { it.id != segments.last() }
                return call.respond(HttpStatusCode.NoContent)
            }
            // Replaces all commands, as it does on the real Discord.
            HttpMethod.Put ->
                commands[scope] =
                    (body as JsonArray).map {
                        Command("${lastCommandId.incrementAndGet()}", it.text("name"))
                    }
        }
        call.json(
            commands.getValue(scope).joinToString(prefix = "[", postfix = "]") {
                val server = if (scope == GLOBAL) "" else """"guild_id":"$scope","""
                """{"id":"${it.id}","application_id":"$BOT_ID",$server"version":"1","type":1,
                "name":"${it.name}","description":"-","default_member_permissions":null}"""
            },
        )
    }

    // Gateway

    private inner class Connection(private val session: DefaultWebSocketServerSession) {
        // Discord compresses the whole connection as one stream.
        private val deflater = Deflater()
        private val sending = Mutex()

        suspend fun send(message: String) = sending.withLock {
            val bytes = ByteArrayOutputStream()
            DeflaterOutputStream(bytes, deflater, true).apply {
                write(message.toByteArray())
                flush()
            }
            session.send(Frame.Binary(true, bytes.toByteArray()))
        }

        suspend fun run() {
            check(session.call.request.queryParameters["compress"] == "zlib-stream")
            send("""{"op":10,"d":{"heartbeat_interval":41250},"s":null,"t":null}""")
            try {
                for (frame in session.incoming) {
                    val message = Json.parseToJsonElement((frame as Frame.Text).readText())
                    receive(message.jsonObject)
                }
            } finally {
                deflater.end()
            }
        }

        private suspend fun receive(message: JsonObject) {
            val data = message.getValue("d")
            when (message.getValue("op").jsonPrimitive.int) {
                HEARTBEAT -> send("""{"op":11,"d":null,"s":null,"t":null}""")
                IDENTIFY -> {
                    check(data.text("token") == BOT_TOKEN)
                    gatewayLock.withLock { connection = this }
                    identifies.send(data.jsonObject)
                }
                RESUME -> {
                    check(data.text("token") == BOT_TOKEN)
                    check(data.text("session_id") == "session$sessionNumber")
                    check(session.call.request.header(ORIGINAL_HOST) == RESUME_HOST)
                    gatewayLock.withLock {
                        connection = this
                        events.drop(data.text("seq").toInt()).forEach { send(it) }
                    }
                    sendEvent("RESUMED", "{}")
                    resumes.send(data.jsonObject)
                }
            }
        }
    }

    /** While the bot is disconnected, events are kept for when it resumes the session. */
    suspend fun sendEvent(type: String, data: String) = gatewayLock.withLock {
        val event = """{"op":0,"t":"$type","s":${events.size + 1},"d":$data}"""
        events += event
        connection?.send(event)
    }

    /** Tells the bot to connect again. Whatever is sent from now on is missed at first. */
    suspend fun requestReconnect(sessionIsLost: Boolean = false) = gatewayLock.withLock {
        connection?.send(
            if (sessionIsLost) """{"op":9,"d":false,"s":null,"t":null}"""
            else """{"op":7,"d":null,"s":null,"t":null}""",
        )
        connection = null
    }

    /**
     * Starts a session and sends [servers], which has the contents of each server by its ID.
     *
     * The bot goes through its servers as soon as it hears that the session has started. The first
     * time, Kord has to ask the HTTP API which they are. That is answered once all contents are
     * sent and [contentsAreRead] returns. The real Discord makes no such promise, but the bot
     * depends on it: it can't list the members of a server that Kord hasn't cached.
     */
    suspend fun startSession(servers: Map<String, String>, contentsAreRead: suspend () -> Unit) {
        val lookup = if (sessionNumber == 0) HeldLookup() else null
        heldLookup = lookup
        gatewayLock.withLock {
            sessionNumber++
            events.clear()
        }
        val unavailable = servers.keys.joinToString { """{"id":"$it","unavailable":true}""" }
        sendEvent(
            "READY",
            """{"v":10,"user":${user(BOT_ID, isBot = true)},"session_id":"session$sessionNumber",
            "resume_gateway_url":"wss://$RESUME_HOST","private_channels":[],"shard":[0,1],
            "guilds":[$unavailable],"application":{"id":"$BOT_ID","flags":0},"_trace":[]}""",
        )
        lookup?.let { waitFor("the bot to look up its servers") { it.arrived.await() } }
        servers.values.forEach { sendEvent("GUILD_CREATE", it) }
        contentsAreRead()
        heldLookup = null
        lookup?.released?.complete(Unit)
    }

    private companion object {
        const val ORIGINAL_HOST = "X-Original-Host"
        const val RESUME_HOST = "gateway-us-east1-b.discord.gg"
        const val HEARTBEAT = 1
        const val IDENTIFY = 2
        const val RESUME = 6
    }
}

private suspend fun ApplicationCall.json(body: String) =
    respondText(body, ContentType.Application.Json)

private suspend fun ApplicationCall.error(status: HttpStatusCode, message: String, code: Int) =
    respondText("""{"message":"$message","code":$code}""", ContentType.Application.Json, status)

fun JsonElement.text(key: String): String = jsonObject.getValue(key).jsonPrimitive.content
