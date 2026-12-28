package com.lurkerbot.core.discordUser

interface DiscordUserRepository {
    fun getAllUsers(): Map<String, UserInDiscord>

    fun getUserInDiscord(userId: String): UserInDiscord?

    /** Every user whose username starts with [prefix], ignoring case, in any order. */
    fun getUsersByUsernamePrefix(prefix: String): List<UserInDiscord>

    fun saveUserInDiscord(user: UserInDiscord)

    fun removeUserInDiscord(user: UserInDiscord)
}
