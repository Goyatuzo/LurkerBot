package com.lurkerbot.core.discordUser

data class UserInDiscord(val discriminator: String, val userId: String, val username: String) {
    /** Only accounts that still have an old-style name need the discriminator to be told apart. */
    val displayName: String
        get() = if (discriminator == "0") username else tag

    /** The name with its discriminator, even the "0" that Discord gives accounts without one. */
    val tag: String
        get() = "$username#$discriminator"
}
