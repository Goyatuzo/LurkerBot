package com.lurkerbot

import dev.kord.common.entity.DiscordChannel
import dev.kord.common.entity.DiscordOptionallyMemberUser
import dev.kord.core.Kord
import dev.kord.gateway.DefaultGateway
import dev.kord.gateway.ratelimit.IdentifyRateLimiter
import io.ktor.client.HttpClient
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy

/** Checks the [token] with Discord. Tests pass an [httpClient] that leads to a fake Discord. */
suspend fun connectToDiscord(token: String, httpClient: HttpClient? = null): Kord =
    Kord(token) {
        this.httpClient = httpClient
        // The same gateways as Kord makes by default, apart from the workaround.
        gateways { resources, shards ->
            val rateLimiter = IdentifyRateLimiter(resources.maxConcurrency, defaultDispatcher)
            shards.map {
                DefaultGateway {
                    client = resources.httpClient
                    identifyRateLimiter = rateLimiter
                }
                    .apply { ignoreApplicationIdOfChannels() }
            }
        }
    }

/**
 * Discord may send null as a channel's `application_id`. Kord 0.18.1 can't read that and drops the
 * whole event, which can be a server with all its members or a slash command. The bot doesn't use
 * the field, so this makes Kord skip it, as it does with fields it doesn't know.
 *
 * Renaming fields has a side effect: serialization then refuses to read a mentioned user, because
 * Kord lists "member" both as the name of a field and as another name for it. Renaming that field
 * avoids this, and "member" is still read, as its other name.
 *
 * Kord has no setting for this, so it replaces a private field. If a new version of Kord renames
 * the field, or a new version of Java forbids this, the bot fails at startup.
 *
 * Remove this, and the call to `gateways` above, once Kord is upgraded to a release that includes
 * https://github.com/kordlib/kord/pull/1072. The first one after 0.18.1 should.
 */
@OptIn(ExperimentalSerializationApi::class)
private fun DefaultGateway.ignoreApplicationIdOfChannels() {
    val channel = DiscordChannel.serializer().descriptor
    val mentionedUser = DiscordOptionallyMemberUser.serializer().descriptor
    val parser = DefaultGateway::class.java.getDeclaredField("jsonParser")
    parser.isAccessible = true
    parser.set(
        this,
        Json(from = parser.get(this) as Json) {
            namingStrategy = JsonNamingStrategy { descriptor, _, name ->
                when {
                    descriptor == channel && name == "application_id" -> "ignored $name"
                    descriptor == mentionedUser && name == "member" -> "renamed $name"
                    else -> name
                }
            }
        },
    )
}
