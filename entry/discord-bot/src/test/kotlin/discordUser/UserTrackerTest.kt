package com.lurkerbot.discordUser

import com.google.common.truth.Truth.assertThat
import com.lurkerbot.core.discordUser.DiscordUserRepository
import com.lurkerbot.core.discordUser.UserInDiscord
import com.lurkerbot.mockUser
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Test

class UserTrackerTest {
    private val repository = mockk<DiscordUserRepository>(relaxUnitFun = true)
    private val userTracker = UserTracker(repository)

    private val user = mockUser("1234", username = "lurker", discriminator = "0042")
    private val storedUser =
        UserInDiscord(discriminator = "0042", userId = "1234", username = "lurker")

    @Test
    fun `Users loaded at startup are tracked without another lookup`() {
        every { repository.getAllUsers() } returns mapOf("1234" to storedUser)

        userTracker.initialize()

        assertThat(userTracker.userIsBeingTracked("1234")).isTrue()
        verify(exactly = 0) { repository.getUserInDiscord(any()) }
    }

    @Test
    fun `The tracked cache wins over the untracked one`() {
        every { repository.getUserInDiscord("1234") } returns null
        userTracker.userIsBeingTracked("1234")

        // The user is in both caches if they appear in a later load, such as after a reconnect.
        every { repository.getAllUsers() } returns mapOf("1234" to storedUser)
        userTracker.initialize()

        assertThat(userTracker.userIsBeingTracked("1234")).isTrue()
    }

    @Test
    fun `A stored user that isn't cached is looked up once`() {
        every { repository.getUserInDiscord("1234") } returns storedUser

        assertThat(userTracker.userIsBeingTracked("1234")).isTrue()
        assertThat(userTracker.userIsBeingTracked("1234")).isTrue()

        verify(exactly = 1) { repository.getUserInDiscord("1234") }
    }

    @Test
    fun `An unknown user is looked up once and then remembered as untracked`() {
        every { repository.getUserInDiscord("1234") } returns null

        assertThat(userTracker.userIsBeingTracked("1234")).isFalse()
        assertThat(userTracker.userIsBeingTracked("1234")).isFalse()

        verify(exactly = 1) { repository.getUserInDiscord("1234") }
    }

    @Test
    fun `Adding a user remembered as untracked saves and tracks them`() {
        every { repository.getUserInDiscord("1234") } returns null
        userTracker.userIsBeingTracked("1234")

        userTracker.addUser(user)

        assertThat(userTracker.userIsBeingTracked("1234")).isTrue()
        verify(exactly = 1) {
            repository.getUserInDiscord("1234")
            repository.saveUserInDiscord(storedUser)
        }
        confirmVerified(repository)
    }

    @Test
    fun `Removing a tracked user deletes them and stops tracking without another lookup`() {
        userTracker.addUser(user)

        userTracker.removeUser(user)

        assertThat(userTracker.userIsBeingTracked("1234")).isFalse()
        verify(exactly = 1) {
            repository.saveUserInDiscord(storedUser)
            repository.removeUserInDiscord(storedUser)
        }
        confirmVerified(repository)
    }

    @Test
    fun `A removed user can be added again`() {
        userTracker.addUser(user)
        userTracker.removeUser(user)

        userTracker.addUser(user)

        assertThat(userTracker.userIsBeingTracked("1234")).isTrue()
        verify(exactly = 0) { repository.getUserInDiscord(any()) }
    }
}
