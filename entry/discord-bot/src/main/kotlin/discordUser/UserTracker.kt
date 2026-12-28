package com.lurkerbot.discordUser

import com.lurkerbot.core.discordUser.DiscordUserRepository
import com.lurkerbot.core.discordUser.UserInDiscord

class UserTracker(private val discordUserRepository: DiscordUserRepository) {
    private val beingTracked: MutableMap<String, UserInDiscord> = mutableMapOf()
    private val notBeingTracked: MutableSet<String> = mutableSetOf()

    fun initialize() {
        beingTracked.putAll(discordUserRepository.getAllUsers())
    }

    fun userIsBeingTracked(userId: String): Boolean {
        if (beingTracked.containsKey(userId)) return true
        if (notBeingTracked.contains(userId)) return false

        discordUserRepository.getUserInDiscord(userId)?.let {
            beingTracked[userId] = it
            return true
        }

        notBeingTracked.add(userId)
        return false
    }

    fun addUser(user: UserInDiscord) {
        discordUserRepository.saveUserInDiscord(user)
        notBeingTracked.remove(user.userId)
        beingTracked[user.userId] = user
    }

    fun removeUser(user: UserInDiscord) {
        discordUserRepository.removeUserInDiscord(user)
        notBeingTracked.add(user.userId)
        beingTracked.remove(user.userId)
    }
}
