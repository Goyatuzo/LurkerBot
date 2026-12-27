package com.lurkerbot

import java.util.concurrent.atomic.AtomicLong

// What FakeDiscord sends. See there for where these come from.

private val lastId = AtomicLong(800000000000000000)

/** An ID that nothing else has. */
fun newId(): String = "${lastId.incrementAndGet()}"

fun user(id: String, isBot: Boolean = false): String =
    """{"id":"$id","username":"user$id","global_name":"User","discriminator":"0","avatar":null,
    "bot":$isBot,"public_flags":0,"flags":0,"banner":null,"accent_color":null,
    "avatar_decoration_data":null,"primary_guild":null}"""

private fun member(user: String, extra: String = ""): String =
    """{"user":$user,"nick":null,"avatar":null,"banner":null,"roles":[],
    "joined_at":"2022-01-01T00:00:00.123000+00:00","premium_since":null,"deaf":false,"mute":false,
    "flags":0,"pending":false,"communication_disabled_until":null$extra}"""

enum class ChannelKind(val type: Int) {
    TEXT(0),
    VOICE(2),
}

/** Discord leaves `application_id` out or, more recently, may send null. */
fun channel(kind: ChannelKind, nullApplicationId: Boolean = false): String {
    val applicationId = if (nullApplicationId) """"application_id":null,""" else ""
    return """{"id":"${newId()}","type":${kind.type},$applicationId"name":"$kind","position":0,
        "flags":0,"topic":null,"nsfw":false,"rate_limit_per_user":0,"last_message_id":null,
        "parent_id":null,"permission_overwrites":[]}"""
}

/** The activities are the ones a user has in Discord, such as [game]. */
fun presence(userId: String, server: String, vararg activities: String): String =
    """{"user":{"id":"$userId"},"guild_id":"$server","status":"online",
    "activities":[${activities.joinToString()}],"client_status":{"desktop":"online"}}"""

fun game(name: String, state: String): String =
    """{"id":"ec0b28a579ecb4bd","name":"$name","type":0,"created_at":1766700000123,
    "timestamps":{"start":1766700000000},"application_id":"383226320970055681","flags":0,
    "state":"$state","details":"Ranked","assets":{"large_image":"1","large_text":"Radiant"}}"""

const val CUSTOM_STATUS =
    """{"id":"custom","name":"Custom Status","type":4,"state":"hello","created_at":1766700000123}"""

/** What both the HTTP API and the gateway say about a server. */
fun serverFields(id: String): String =
    """"id":"$id","name":"Server","icon":null,"splash":null,"discovery_splash":null,
    "owner_id":"1","region":"us-east","home_header":null,"afk_channel_id":null,"afk_timeout":300,"verification_level":1,
    "default_message_notifications":1,"explicit_content_filter":0,"emojis":[],"stickers":[],
    "features":["COMMUNITY"],"mfa_level":0,"application_id":null,"system_channel_id":null,
    "system_channel_flags":0,"rules_channel_id":null,"max_members":500000,"vanity_url_code":null,
    "description":null,"banner":null,"premium_tier":0,"premium_subscription_count":0,
    "preferred_locale":"en-US","public_updates_channel_id":null,"nsfw_level":0,
    "premium_progress_bar_enabled":false,"safety_alerts_channel_id":null,
    "roles":[{"id":"$id","name":"@everyone","color":0,"hoist":false,"icon":null,
    "unicode_emoji":null,"position":0,"permissions":"2248473465835073","managed":false,
    "mentionable":false,"flags":0}]"""

/** A server that has loaded, whose members are the bot and everyone with an entry in [playing]. */
fun serverContents(
    id: String,
    channel: String,
    playing: Map<String, String> = emptyMap(),
): String {
    val members = playing.keys.map { member(user(it)) } + member(user(BOT_ID, isBot = true))
    val presences = playing.map { (userId, game) -> presence(userId, id, game) }
    return """{${serverFields(id)},"joined_at":"2022-01-01T00:00:00.123000+00:00","large":false,
        "unavailable":false,"member_count":${members.size},"voice_states":[],"threads":[],
        "stage_instances":[],"guild_scheduled_events":[],"soundboard_sounds":[],
        "channels":[$channel],"members":$members,"presences":$presences}"""
}

/** A message in [SERVER_A] that mentions the user [mentioned]. */
fun messageMentioning(mentioned: String, author: String): String {
    val memberFields =
        """{"nick":"Nickname","avatar":null,"roles":[],"premium_since":null,
        "joined_at":"2022-01-01T00:00:00.123000+00:00","deaf":false,"mute":false,"flags":0,
        "pending":false,"communication_disabled_until":null}"""
    val mention = user(mentioned).dropLast(1) + ""","member":$memberFields}"""
    return """{"id":"${newId()}","type":0,"channel_id":"1","guild_id":"$SERVER_A","content":"",
        "author":${user(author)},"member":$memberFields,"mentions":[$mention],
        "timestamp":"2022-01-01T00:00:00.123000+00:00","edited_timestamp":null,"tts":false,
        "mention_everyone":false,"mention_roles":[],"attachments":[],"embeds":[],"pinned":false,
        "flags":0,"components":[]}"""
}

/** A user running the slash command [name] in [channel]. */
fun commandInteraction(id: String, name: String, userId: String, channel: String): String {
    val permissions = ""","permissions":"2248473465835073""""
    return """{"id":"$id","application_id":"$BOT_ID","type":2,"token":"token$id","version":1,
        "guild_id":"$SERVER_A","guild":{"id":"$SERVER_A","locale":"en-US","features":[]},
        "channel_id":"1","channel":$channel,"member":${member(user(userId), permissions)},
        "locale":"en-US","guild_locale":"en-US","app_permissions":"2248473465835073",
        "entitlements":[],"authorizing_integration_owners":{"0":"$SERVER_A"},"context":0,
        "attachment_size_limit":10485760,"data":{"id":"1","name":"$name","type":1}}"""
}
