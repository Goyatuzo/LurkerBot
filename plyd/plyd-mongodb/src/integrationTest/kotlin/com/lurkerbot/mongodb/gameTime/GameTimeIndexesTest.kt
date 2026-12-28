package com.lurkerbot.mongodb.gameTime

import com.google.common.truth.Truth.assertThat
import com.lurkerbot.mongodb.MongoIntegrationTest
import com.mongodb.MongoCommandException
import com.mongodb.client.model.Aggregates.match
import com.mongodb.client.model.Filters.and
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Filters.gte
import com.mongodb.client.model.IndexOptions
import com.mongodb.client.model.Indexes.ascending
import java.time.LocalDateTime
import org.bson.Document
import org.junit.Assert.assertThrows
import org.junit.Test

class GameTimeIndexesTest : MongoIntegrationTest() {
    private val repository = MongoTimerRepository(mongoClient)

    private val noon = LocalDateTime.of(2022, 1, 1, 12, 0)

    private val byUser = "IXSCAN { userId: 1, sessionEnd: -1 }"
    private val byTime = "IXSCAN { sessionEnd: 1 }"
    private val byGame = "IXSCAN { gameName: 1, sessionEnd: 1 }"

    /** Many users, games and days, so that the best index for each query is clear. */
    private fun saveSessions() {
        for (user in 1..10) {
            for (day in 0L..29L) {
                val begin = noon.plusDays(day).plusMinutes(user.toLong())
                repository.saveTimeRecord(
                    timeRecord(begin, begin.plusHours(1), "Game ${day % 10}", "user $user"),
                )
            }
        }
    }

    /** How MongoDB found the documents for [query], as recorded by its profiler. */
    private fun planOf(query: () -> Unit): String {
        val database = mongoClient.getDatabase("lurker-bot")
        database.runCommand(Document("profile", 2))
        try {
            query()
        } finally {
            database.runCommand(Document("profile", 0))
        }
        val plan =
            rawCollection("system.profile")
                .find(and(eq("ns", "lurker-bot.game_time"), eq("command.aggregate", "game_time")))
                .single()
                .getString("planSummary")
        rawCollection("system.profile").drop()
        return plan
    }

    private fun indexNames() =
        rawCollection("game_time").listIndexes().map { it.getString("name") }.toList()

    @Test
    fun `Queries read the whole collection without the indexes`() {
        saveSessions()

        assertThat(planOf { repository.mostRecentEntries("user 1", 8) }).isEqualTo("COLLSCAN")
    }

    @Test
    fun `Every query uses an index`() {
        saveSessions()
        createGameTimeIndexes(mongoClient)
        val from = noon.plusDays(15)

        assertThat(planOf { repository.mostRecentEntries("user 1", 8) }).isEqualTo(byUser)
        assertThat(planOf { repository.getSummedTimeRecordsFor("user 1", from) }).isEqualTo(byUser)
        assertThat(planOf { repository.getGroupedTimeRecordsByDate(from) }).isEqualTo(byTime)
        // Which of the two is better depends on how many people play the game.
        assertThat(planOf { repository.getSummedGameTimeRecordsFor("user 1", "Game 1", from) })
            .isAnyOf(byUser, byGame)
    }

    @Test
    fun `LurkerSite's query for one game uses an index`() {
        saveSessions()
        createGameTimeIndexes(mongoClient)

        // The first step of `hours_sum_past_year` in LurkerSite's web/api/stats/game_name.py.
        val filter = and(eq("gameName", "Game 1"), gte("sessionEnd", noon))
        val plan = planOf { rawCollection("game_time").aggregate(listOf(match(filter))).forEach {} }

        assertThat(plan).isEqualTo(byGame)
    }

    @Test
    fun `Creating the indexes again changes nothing`() {
        createGameTimeIndexes(mongoClient)
        val names = indexNames()
        createGameTimeIndexes(mongoClient)

        assertThat(names).hasSize(4) // With the one on _id
        assertThat(indexNames()).containsExactlyElementsIn(names)
    }

    @Test
    fun `An index made by hand under another name is reported after creating the others`() {
        rawCollection("game_time")
            .createIndex(ascending("sessionEnd"), IndexOptions().name("by hand"))

        assertThrows(MongoCommandException::class.java) { createGameTimeIndexes(mongoClient) }

        assertThat(indexNames())
            .containsExactly(
                "_id_",
                "by hand",
                "userId_1_sessionEnd_-1",
                "gameName_1_sessionEnd_1",
            )
    }
}
