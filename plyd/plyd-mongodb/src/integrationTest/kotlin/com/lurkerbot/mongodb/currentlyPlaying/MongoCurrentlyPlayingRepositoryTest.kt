package com.lurkerbot.mongodb.currentlyPlaying

import com.google.common.truth.Truth.assertThat
import com.lurkerbot.core.currentlyPlaying.CurrentlyPlaying
import com.lurkerbot.mongodb.MongoIntegrationTest
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Date
import org.bson.Document
import org.junit.Test

class MongoCurrentlyPlayingRepositoryTest : MongoIntegrationTest() {
    private val repository = MongoCurrentlyPlayingRepository(mongoClient)

    private val begin = LocalDateTime.of(2022, 1, 1, 12, 0)

    private fun session(
        userId: String = "1234",
        gameName: String = "Dota 2",
        gameDetail: String? = "Ranked",
    ) =
        CurrentlyPlaying.from(
            timeRecord(begin, begin, gameName, userId, gameDetail),
            serverId = "server",
        )

    @Test
    fun `A saved session can be found by user`() {
        repository.save(session())
        repository.save(session(userId = "5678", gameName = "Chess"))

        assertThat(repository.getByDiscordUserId("1234")).isEqualTo(session())
        assertThat(repository.getByDiscordUserId("unknown")).isNull()
    }

    @Test
    fun `Missing details are read back as null`() {
        repository.save(session(gameDetail = null))

        assertThat(repository.getByDiscordUserId("1234")).isEqualTo(session(gameDetail = null))
    }

    @Test
    fun `Saving replaces the user's session, including details the new one doesn't have`() {
        repository.save(session())
        val replacement = session(gameName = "Chess", gameDetail = null)

        repository.save(replacement)

        assertThat(rawCollection("currently_playing").countDocuments()).isEqualTo(1)
        assertThat(repository.getByDiscordUserId("1234")).isEqualTo(replacement)
    }

    @Test
    fun `Removing a session leaves other users' sessions alone`() {
        repository.save(session())
        repository.save(session(userId = "5678"))

        repository.removeByDiscordUserId("1234")
        repository.removeByDiscordUserId("unknown")

        assertThat(repository.getByDiscordUserId("1234")).isNull()
        assertThat(repository.getByDiscordUserId("5678")).isEqualTo(session(userId = "5678"))
    }

    @Test
    fun `Clearing removes every session`() {
        repository.save(session())
        repository.save(session(userId = "5678"))

        repository.clearCurrentlyPlaying()

        assertThat(rawCollection("currently_playing").countDocuments()).isEqualTo(0)
    }

    @Test
    fun `A session with missing and unknown fields can be read`() {
        rawCollection("currently_playing")
            .insertOne(
                Document("userId", "1234")
                    .append("sessionBegin", Date.from(begin.toInstant(ZoneOffset.UTC)))
                    .append("gameName", "Dota 2")
                    .append("serverId", "server")
                    .append("unknown", true),
            )

        assertThat(repository.getByDiscordUserId("1234"))
            .isEqualTo(
                CurrentlyPlaying(
                    sessionBegin = begin,
                    gameName = "Dota 2",
                    userId = "1234",
                    serverId = "server",
                    gameDetail = null,
                    gameState = null,
                    largeAssetText = null,
                    smallAssetText = null,
                ),
            )
    }
}
