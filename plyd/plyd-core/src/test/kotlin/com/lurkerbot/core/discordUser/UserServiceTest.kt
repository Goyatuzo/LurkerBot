package com.lurkerbot.core.discordUser

import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import com.google.common.truth.Truth.assertThat
import com.lurkerbot.core.error.UserNotFound
import io.mockk.every
import io.mockk.mockk
import org.junit.Test

class UserServiceTest {
    private val repository = mockk<DiscordUserRepository>()
    private val service = UserService(repository)

    @Test
    fun `A stored user is found`() {
        val user = UserInDiscord(discriminator = "0042", userId = "1234", username = "lurker")
        every { repository.getUserInDiscord("1234") } returns user

        assertThat(service.getUserByDiscordId("1234")).isEqualTo(Ok(user))
    }

    @Test
    fun `An unknown user is not found`() {
        every { repository.getUserInDiscord("1234") } returns null

        assertThat(service.getUserByDiscordId("1234")).isEqualTo(Err(UserNotFound))
    }

    @Test
    fun `Users are looked up by username only and can be found by their full name`() {
        val user = UserInDiscord(discriminator = "0042", userId = "1234", username = "lurker")
        every { repository.getUsersByUsernamePrefix("lurker") } returns listOf(user)

        assertThat(service.suggestUsers("lurker#0")).containsExactly(user)
        assertThat(service.getUserByName("lurker#0042")).isEqualTo(Ok(user))
    }

    @Test
    fun `Too little text doesn't look anyone up`() {
        // The repository mock would throw
        listOf("", " ", "l", "l#0042", "#0042").forEach {
            assertThat(service.suggestUsers(it)).isEmpty()
        }
        listOf("", " ", "#0042").forEach {
            assertThat(service.getUserByName(it)).isEqualTo(Err(UserNotFound))
        }
    }
}
