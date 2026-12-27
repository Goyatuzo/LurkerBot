package com.lurkerbot.mongodb.currentlyPlaying

import com.lurkerbot.core.currentlyPlaying.CurrentlyPlaying
import com.lurkerbot.core.currentlyPlaying.CurrentlyPlayingRepository
import com.lurkerbot.mongodb.DATABASE
import com.lurkerbot.mongodb.text
import com.lurkerbot.mongodb.textOrNull
import com.lurkerbot.mongodb.time
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.ReplaceOptions
import com.mongodb.kotlin.client.MongoClient
import com.mongodb.kotlin.client.MongoCollection
import io.github.oshai.kotlinlogging.KotlinLogging
import org.bson.Document

class MongoCurrentlyPlayingRepository(private val mongoClient: MongoClient) :
    CurrentlyPlayingRepository {
    private val logger = KotlinLogging.logger {}

    private fun getCurrentlyPlayingCollection(): MongoCollection<Document> =
        mongoClient.getDatabase(DATABASE).getCollection<Document>("currently_playing")

    override fun save(currentlyPlaying: CurrentlyPlaying) {
        val collection = getCurrentlyPlayingCollection()

        collection.replaceOne(
            eq("userId", currentlyPlaying.userId),
            currentlyPlaying.toDocument(),
            ReplaceOptions().upsert(true),
        )
        logger.debug { "Saved currently playing: $currentlyPlaying" }
    }

    override fun getByDiscordUserId(userId: String): CurrentlyPlaying? {
        val collection = getCurrentlyPlayingCollection()
        return collection.find(eq("userId", userId)).firstOrNull()?.toCurrentlyPlaying()
    }

    override fun removeByDiscordUserId(userId: String) {
        val collection = getCurrentlyPlayingCollection()
        collection.deleteMany(eq("userId", userId))
        logger.debug { "Deleting currently playing for user: $userId" }
    }

    override fun clearCurrentlyPlaying() {
        getCurrentlyPlayingCollection().drop()
    }
}

private fun CurrentlyPlaying.toDocument(): Document =
    Document()
        .append("sessionBegin", sessionBegin)
        .append("gameName", gameName)
        .append("userId", userId)
        .append("serverId", serverId)
        .append("gameDetail", gameDetail)
        .append("gameState", gameState)
        .append("largeAssetText", largeAssetText)
        .append("smallAssetText", smallAssetText)

private fun Document.toCurrentlyPlaying() =
    CurrentlyPlaying(
        sessionBegin = time("sessionBegin"),
        gameName = text("gameName"),
        userId = text("userId"),
        serverId = text("serverId"),
        gameDetail = textOrNull("gameDetail"),
        gameState = textOrNull("gameState"),
        largeAssetText = textOrNull("largeAssetText"),
        smallAssetText = textOrNull("smallAssetText"),
    )
