package com.lurkerbot.mongodb

import com.google.common.truth.Truth.assertThat
import com.lurkerbot.core.discordUser.UserInDiscord
import com.lurkerbot.mongodb.discordUser.KMongoDiscordUserRepository
import com.lurkerbot.mongodb.gameTime.KMongoTimerRepository
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Date
import org.bson.Document
import org.junit.Test

/**
 * LurkerSite reads this database directly and shares no code with this project. If a test here
 * fails, LurkerSite needs a matching change and existing documents may need migrating.
 */
class LurkerSiteContractTest : MongoIntegrationTest() {
    private val timerRepository = KMongoTimerRepository(mongoClient)
    private val userRepository = KMongoDiscordUserRepository(mongoClient)

    private val begin = LocalDateTime.of(2022, 1, 1, 12, 0)
    private val end = begin.plusMinutes(90)

    private fun utcDate(time: LocalDateTime): Date = Date.from(time.toInstant(ZoneOffset.UTC))

    private fun storedWithoutId(collection: String): Map<String, Any?> =
        rawCollection(collection).find().single().filterKeys { it != "_id" }

    @Test
    fun `A session is stored in game_time under the field names LurkerSite reads`() {
        timerRepository.saveTimeRecord(timeRecord(begin, end))

        assertThat(storedWithoutId("game_time"))
            .containsExactly(
                "userId",
                "1234",
                "gameName",
                "Dota 2",
                "gameDetail",
                "Ranked",
                "gameState",
                "Playing",
                "largeAssetText",
                "lv7",
                "smallAssetText",
                "Axe",
                "sessionBegin",
                utcDate(begin),
                "sessionEnd",
                utcDate(end),
            )
    }

    @Test
    fun `Missing details are stored as nulls`() {
        timerRepository.saveTimeRecord(
            timeRecord(
                begin,
                end,
                gameDetail = null,
                gameState = null,
                largeAssetText = null,
                smallAssetText = null,
            ),
        )

        assertThat(storedWithoutId("game_time"))
            .containsExactly(
                "userId",
                "1234",
                "gameName",
                "Dota 2",
                "gameDetail",
                null,
                "gameState",
                null,
                "largeAssetText",
                null,
                "smallAssetText",
                null,
                "sessionBegin",
                utcDate(begin),
                "sessionEnd",
                utcDate(end),
            )
    }

    @Test
    fun `A user is stored in discord_db_user under the field names LurkerSite reads`() {
        userRepository.saveUserInDiscord(
            UserInDiscord(discriminator = "0042", userId = "1234", username = "lurker"),
        )

        assertThat(storedWithoutId("discord_db_user"))
            .containsExactly("userId", "1234", "username", "lurker", "discriminator", "0042")
    }

    @Test
    fun `LurkerSite's feed query returns the latest sessions with their length in hours`() {
        timerRepository.saveTimeRecord(timeRecord(begin, end))
        timerRepository.saveTimeRecord(
            timeRecord(begin, end.plusHours(1), gameName = "Chess", gameDetail = null),
        )
        timerRepository.saveTimeRecord(timeRecord(begin, end, userId = "5678"))

        val feed = rawCollection("game_time").aggregate(feedPipeline("1234")).toList()

        assertThat(feed.map { it["_id"] is String }).containsExactly(true, true)
        assertThat(feed.map { it.filterKeys { key -> key != "_id" } })
            .containsExactly(
                mapOf(
                    "gameName" to "Chess",
                    "gameDetail" to null,
                    "gameState" to "Playing",
                    "largeAssetText" to "lv7",
                    "smallAssetText" to "Axe",
                    "time" to 2.5,
                    "sessionEnd" to utcDate(end.plusHours(1)),
                ),
                mapOf(
                    "gameName" to "Dota 2",
                    "gameDetail" to "Ranked",
                    "gameState" to "Playing",
                    "largeAssetText" to "lv7",
                    "smallAssetText" to "Axe",
                    "time" to 1.5,
                    "sessionEnd" to utcDate(end),
                ),
            )
            .inOrder()
    }

    /** Copied from `get_feed` in LurkerSite's web/api/game_time.py. */
    private fun feedPipeline(userId: String): List<Document> =
        listOf(
                """{"${'$'}match": {"userId": "$userId"}}""",
                """{"${'$'}sort": {"sessionEnd": -1}}""",
                """{"${'$'}limit": 5}""",
                """
            {"${'$'}project": {
                "_id": {"${'$'}toString": "${'$'}_id"},
                "gameName": 1,
                "gameDetail": 1,
                "gameState": 1,
                "largeAssetText": 1,
                "smallAssetText": 1,
                "time": {"${'$'}sum": {"${'$'}divide": [
                    {"${'$'}subtract": ["${'$'}sessionEnd", "${'$'}sessionBegin"]}, 3600000
                ]}},
                "sessionEnd": "${'$'}sessionEnd"
            }}
            """,
            )
            .map(Document::parse)
}
