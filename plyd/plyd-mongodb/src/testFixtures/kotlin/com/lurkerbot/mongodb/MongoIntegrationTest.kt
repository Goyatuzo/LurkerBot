package com.lurkerbot.mongodb

import com.lurkerbot.core.gameTime.TimeRecord
import com.mongodb.client.MongoClient
import com.mongodb.client.MongoCollection
import java.time.LocalDateTime
import org.bson.Document
import org.junit.Before
import org.litote.kmongo.KMongo
import org.testcontainers.mongodb.MongoDBContainer

/** Gives each test an empty `lurker-bot` database in a MongoDB container shared by all tests. */
abstract class MongoIntegrationTest {
    protected val connectionString: String = sharedConnectionString
    protected val mongoClient: MongoClient = sharedClient

    @Before
    fun emptyDatabase() {
        mongoClient.getDatabase(DATABASE).drop()
    }

    /** Raw documents, to check what is stored without going through the Kotlin models. */
    protected fun rawCollection(name: String): MongoCollection<Document> =
        mongoClient.getDatabase(DATABASE).getCollection(name)

    protected fun timeRecord(
        sessionBegin: LocalDateTime,
        sessionEnd: LocalDateTime,
        gameName: String = "Dota 2",
        userId: String = "1234",
        gameDetail: String? = "Ranked",
        gameState: String? = "Playing",
        largeAssetText: String? = "lv7",
        smallAssetText: String? = "Axe",
    ) =
        TimeRecord(
            sessionBegin,
            sessionEnd,
            gameName,
            userId,
            gameDetail,
            gameState,
            largeAssetText,
            smallAssetText,
        )

    companion object {
        private const val DATABASE = "lurker-bot"

        // Testcontainers removes the container when the JVM exits.
        private val sharedConnectionString: String by lazy {
            // Keep the version in step with docker-compose.yml.
            MongoDBContainer("mongo:5.0.11").apply { start() }.connectionString
        }
        private val sharedClient: MongoClient by lazy {
            KMongo.createClient(sharedConnectionString)
        }
    }
}
