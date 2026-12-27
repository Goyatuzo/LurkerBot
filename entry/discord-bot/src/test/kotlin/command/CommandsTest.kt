package com.lurkerbot.command

import com.google.common.truth.Truth.assertThat
import com.lurkerbot.core.currentlyPlaying.CurrentlyPlayingService
import com.lurkerbot.core.discordUser.DiscordUserRepository
import com.lurkerbot.core.discordUser.UserInDiscord
import com.lurkerbot.discordUser.UserTracker
import com.lurkerbot.testUser
import dev.kord.common.entity.MessageFlag
import dev.kord.common.entity.Snowflake
import dev.kord.core.Kord
import dev.kord.core.entity.interaction.ApplicationCommandInteraction
import dev.kord.rest.json.request.InteractionApplicationCommandCallbackData
import dev.kord.rest.json.request.MultipartInteractionResponseCreateRequest
import dev.kord.rest.service.InteractionService
import io.mockk.Runs
import io.mockk.called
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.runBlocking
import org.junit.Test

class CommandsTest {
    private val repository = mockk<DiscordUserRepository>(relaxUnitFun = true)
    private val userTracker = UserTracker(repository)
    private val currentlyPlayingService = mockk<CurrentlyPlayingService>(relaxUnitFun = true)

    private val storedUser =
        UserInDiscord(discriminator = "0042", userId = "1234", username = "lurker")

    private val response = slot<MultipartInteractionResponseCreateRequest>()
    private val interaction = mockInteraction()

    /** Fakes Discord at the REST layer, because `respondEphemeral` is an inline function. */
    private fun mockInteraction(): ApplicationCommandInteraction {
        val interactionService = mockk<InteractionService>()
        coEvery {
            interactionService.createInteractionResponse(any(), any(), capture(response))
        } just Runs

        val kord = mockk<Kord>(relaxed = true)
        every { kord.rest.interaction } returns interactionService

        val mocked = mockk<ApplicationCommandInteraction>(relaxed = true)
        every { mocked.id } returns Snowflake("1")
        every { mocked.applicationId } returns Snowflake("2")
        every { mocked.token } returns "token"
        every { mocked.kord } returns kord
        every { mocked.user } returns testUser("1234", username = "lurker", discriminator = "0042")

        return mocked
    }

    private fun reply(): InteractionApplicationCommandCallbackData =
        response.captured.request.data.value!!

    @Test
    fun `add-me drops any leftover session, tracks the user and replies privately`() =
        runBlocking<Unit> {
            every { repository.getUserInDiscord("1234") } returns null

            AddMe(userTracker, currentlyPlayingService).invoke(interaction)

            // Once the user is tracked, a presence event could save the leftover session.
            verifyOrder {
                currentlyPlayingService.removeByUserId("1234")
                repository.saveUserInDiscord(storedUser)
            }
            assertThat(userTracker.userIsBeingTracked("1234")).isTrue()
            assertThat(reply().content.value).isEqualTo("You are now tracked as **lurker#0042**")
            assertThat(reply().flags.value!!.contains(MessageFlag.Ephemeral)).isTrue()
        }

    @Test
    fun `add-me leaves the number out for accounts with the newer kind of username`() =
        runBlocking<Unit> {
            every { repository.getUserInDiscord("1234") } returns null
            every { interaction.user } returns
                testUser("1234", username = "lurker", discriminator = "0")

            AddMe(userTracker, currentlyPlayingService).invoke(interaction)

            assertThat(reply().content.value).isEqualTo("You are now tracked as **lurker**")
        }

    @Test
    fun `add-me keeps the open session of a user who is already tracked`() =
        runBlocking<Unit> {
            every { repository.getUserInDiscord("1234") } returns storedUser

            AddMe(userTracker, currentlyPlayingService).invoke(interaction)

            verify(exactly = 1) { repository.saveUserInDiscord(storedUser) }
            verify { currentlyPlayingService wasNot called }
        }

    @Test
    fun `remove-me removes the user, drops their open session and replies privately`() =
        runBlocking<Unit> {
            userTracker.addUser(interaction.user)

            RemoveMe(userTracker, currentlyPlayingService).invoke(interaction)

            // Untracking first stops new presence events from reopening the session.
            verifyOrder {
                repository.removeUserInDiscord(storedUser)
                currentlyPlayingService.removeByUserId("1234")
            }
            assertThat(userTracker.userIsBeingTracked("1234")).isFalse()
            assertThat(reply().content.value)
                .isEqualTo(
                    "Future game sessions will not be recorded. Existing records can be deleted with a separate command.",
                )
            assertThat(reply().flags.value!!.contains(MessageFlag.Ephemeral)).isTrue()
        }
}
