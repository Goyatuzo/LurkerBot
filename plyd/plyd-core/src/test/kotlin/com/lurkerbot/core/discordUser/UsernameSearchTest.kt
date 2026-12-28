package com.lurkerbot.core.discordUser

import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import com.google.common.truth.Truth.assertThat
import com.lurkerbot.core.error.SeveralUsersFound
import com.lurkerbot.core.error.UserNotFound
import org.junit.Test

class UsernameSearchTest {
    private fun user(username: String, discriminator: String = "0") =
        UserInDiscord(discriminator, userId = "$username-$discriminator", username)

    private val lurker = user("lurker")
    private val oldLurker = user("Lurker", "0042")
    private val otherOldLurker = user("Lurker", "0099")

    @Test
    fun `The discriminator is only shown when there is one`() {
        assertThat(lurker.displayName).isEqualTo("lurker")
        assertThat(oldLurker.displayName).isEqualTo("Lurker#0042")
    }

    @Test
    fun `The username prefix leaves out the discriminator and characters no name has`() {
        assertThat(UsernameSearch(" Lurker#00\u0000 ").usernamePrefix).isEqualTo("Lurker")
    }

    @Test
    fun `Suggestions start with what was typed, in alphabetical order`() {
        val users = listOf(otherOldLurker, user("lurk"), oldLurker, lurker, user("other"))

        assertThat(UsernameSearch("LURKE").suggest(users))
            .containsExactly(lurker, oldLurker, otherOldLurker)
            .inOrder()
        assertThat(UsernameSearch("lurker#00").suggest(users))
            .containsExactly(oldLurker, otherOldLurker)
            .inOrder()
    }

    @Test
    fun `The number of suggestions is limited`() {
        val users = (10..30).map { user("lurker$it") }

        assertThat(UsernameSearch("lurker").suggest(users.reversed())).isEqualTo(users.take(10))
    }

    @Test
    fun `A full name identifies a user, and the start of one doesn't`() {
        val users = listOf(oldLurker, otherOldLurker)

        assertThat(UsernameSearch("lurker#0042").identify(users)).isEqualTo(Ok(oldLurker))
        assertThat(UsernameSearch("lurker#00").identify(users)).isEqualTo(Err(UserNotFound))
        assertThat(UsernameSearch("lurke").identify(users)).isEqualTo(Err(UserNotFound))
    }

    @Test
    fun `The discriminator can be left out if only one user has the name`() {
        assertThat(UsernameSearch("lurker").identify(listOf(oldLurker))).isEqualTo(Ok(oldLurker))
        assertThat(UsernameSearch("lurker").identify(listOf(oldLurker, otherOldLurker)))
            .isEqualTo(Err(SeveralUsersFound(listOf(oldLurker, otherOldLurker))))
    }

    @Test
    fun `A name typed with the 0 that Discord gives newer accounts is found`() {
        val users = listOf(oldLurker, lurker)

        assertThat(UsernameSearch("lurker#0").suggest(users)).contains(lurker)
        assertThat(UsernameSearch("Lurker#0").identify(users)).isEqualTo(Ok(lurker))
        assertThat(UsernameSearch("lurker#0").identify(listOf(oldLurker)))
            .isEqualTo(Err(UserNotFound))
    }

    @Test
    fun `The closest match wins, so every suggestion leads to its user`() {
        val lowerCase = user("lurker", "0042")
        val users = listOf(oldLurker, lowerCase, lurker)

        users.forEach {
            assertThat(UsernameSearch(it.displayName).identify(users)).isEqualTo(Ok(it))
        }
    }
}
