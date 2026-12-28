package com.lurkerbot.core.discordUser

import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Result
import com.github.michaelbull.result.toResultOr
import com.lurkerbot.core.error.DomainError
import com.lurkerbot.core.error.UserNotFound

class UserService(private val discordUserRepository: DiscordUserRepository) {
    fun getUserByDiscordId(userId: String): Result<UserInDiscord, DomainError> =
        discordUserRepository.getUserInDiscord(userId).toResultOr { UserNotFound }

    /** Users whose name starts with what was typed so far. */
    fun suggestUsers(input: String): List<UserInDiscord> {
        val search = UsernameSearch(input)
        if (search.usernamePrefix.length < UsernameSearch.MIN_LENGTH_TO_SUGGEST) return emptyList()

        return search.suggest(
            discordUserRepository.getUsersByUsernamePrefix(search.usernamePrefix),
        )
    }

    fun getUserByName(input: String): Result<UserInDiscord, DomainError> {
        val search = UsernameSearch(input)
        if (search.usernamePrefix.isEmpty()) return Err(UserNotFound)

        return search.identify(
            discordUserRepository.getUsersByUsernamePrefix(search.usernamePrefix),
        )
    }
}
