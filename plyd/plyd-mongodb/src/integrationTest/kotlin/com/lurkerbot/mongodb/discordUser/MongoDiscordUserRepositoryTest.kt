package com.lurkerbot.mongodb.discordUser

import com.google.common.truth.Truth.assertThat
import com.lurkerbot.core.discordUser.UserInDiscord
import com.lurkerbot.mongodb.MongoIntegrationTest
import org.bson.Document
import org.junit.Test

class MongoDiscordUserRepositoryTest : MongoIntegrationTest() {
    private val repository = MongoDiscordUserRepository(mongoClient)

    private val user = UserInDiscord(discriminator = "0042", userId = "1234", username = "lurker")
    private val otherUser =
        UserInDiscord(discriminator = "0001", userId = "5678", username = "other")

    @Test
    fun `A saved user can be found by id`() {
        repository.saveUserInDiscord(user)
        repository.saveUserInDiscord(otherUser)

        assertThat(repository.getUserInDiscord("1234")).isEqualTo(user)
        assertThat(repository.getUserInDiscord("unknown")).isNull()
    }

    @Test
    fun `Saving a user again updates their name without adding a second entry`() {
        repository.saveUserInDiscord(user)
        repository.saveUserInDiscord(otherUser)
        val renamed = user.copy(username = "renamed", discriminator = "9999")

        repository.saveUserInDiscord(renamed)

        assertThat(rawCollection("discord_db_user").countDocuments()).isEqualTo(2)
        assertThat(repository.getAllUsers()).containsExactly("1234", renamed, "5678", otherUser)
    }

    @Test
    fun `All users are keyed by id`() {
        assertThat(repository.getAllUsers()).isEmpty()

        repository.saveUserInDiscord(user)
        repository.saveUserInDiscord(otherUser)

        assertThat(repository.getAllUsers()).containsExactly("1234", user, "5678", otherUser)
    }

    @Test
    fun `Removing a user goes by id and leaves other users alone`() {
        repository.saveUserInDiscord(user)
        repository.saveUserInDiscord(otherUser)

        repository.removeUserInDiscord(user.copy(username = "renamed since"))

        assertThat(repository.getAllUsers()).containsExactly("5678", otherUser)
    }

    @Test
    fun `Unknown fields of a user can be read past, and survive an update`() {
        rawCollection("discord_db_user")
            .insertOne(
                Document("userId", "1234")
                    .append("discriminator", "0042")
                    .append("username", "lurker")
                    .append("unknown", true),
            )

        assertThat(repository.getUserInDiscord("1234")).isEqualTo(user)
        assertThat(repository.getAllUsers()).containsExactly("1234", user)

        repository.saveUserInDiscord(user.copy(username = "renamed"))

        val stored = rawCollection("discord_db_user").find().single()
        assertThat(stored["username"]).isEqualTo("renamed")
        assertThat(stored["unknown"]).isEqualTo(true)
    }
}
