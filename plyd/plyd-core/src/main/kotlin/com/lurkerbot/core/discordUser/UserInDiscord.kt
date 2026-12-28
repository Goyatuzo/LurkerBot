package com.lurkerbot.core.discordUser

data class UserInDiscord(val discriminator: String, val userId: String, val username: String) {
    /** Only accounts that still have an old-style name need the discriminator to be told apart. */
    val displayName: String
        get() = if (discriminator == "0") username else "$username#$discriminator"
}
