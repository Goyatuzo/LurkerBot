package com.lurkerbot.core.discordUser

import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import com.github.michaelbull.result.Result
import com.lurkerbot.core.error.DomainError
import com.lurkerbot.core.error.SeveralUsersFound
import com.lurkerbot.core.error.UserNotFound

/**
 * What someone typed to find a user: all or the start of a username, with or without an old-style
 * discriminator. Holds the rules for which users that means, so that they don't depend on how users
 * are stored.
 */
class UsernameSearch(input: String) {
    private val text = input.filterNot(Char::isISOControl).trim()

    val usernamePrefix: String = text.substringBefore('#')

    /** The users to suggest out of [candidates], in the order to show them. */
    fun suggest(candidates: List<UserInDiscord>): List<UserInDiscord> =
        candidates
            .filter { it.tag.startsWith(text, ignoreCase = true) }
            .sortedBy { it.displayName.lowercase() }
            .take(MAX_SUGGESTIONS)

    /** The one user out of [candidates] whose full name was typed. The closest match wins. */
    fun identify(candidates: List<UserInDiscord>): Result<UserInDiscord, DomainError> {
        val matches =
            listOf<(UserInDiscord) -> Boolean>(
                    { it.displayName == text },
                    { it.displayName.equals(text, ignoreCase = true) },
                    { it.tag.equals(text, ignoreCase = true) },
                    { it.username.equals(text, ignoreCase = true) },
                )
                .map(candidates::filter)
                .firstOrNull { it.isNotEmpty() }
                .orEmpty()

        return when (matches.size) {
            0 -> Err(UserNotFound)
            1 -> Ok(matches.single())
            else -> Err(SeveralUsersFound(matches))
        }
    }

    companion object {
        const val MIN_LENGTH_TO_SUGGEST = 2
        const val MAX_SUGGESTIONS = 10
    }
}
