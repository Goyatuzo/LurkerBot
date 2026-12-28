package com.lurkerbot.mongodb.discordUser

import com.lurkerbot.core.discordUser.DiscordUserRepository
import com.lurkerbot.core.discordUser.UserInDiscord
import com.lurkerbot.mongodb.DATABASE
import com.lurkerbot.mongodb.text
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Filters.regex
import com.mongodb.client.model.Updates.combine
import com.mongodb.client.model.Updates.set
import com.mongodb.kotlin.client.MongoClient
import com.mongodb.kotlin.client.MongoCollection
import io.github.oshai.kotlinlogging.KotlinLogging
import java.util.regex.Pattern
import org.bson.Document

class MongoDiscordUserRepository(private val mongoClient: MongoClient) : DiscordUserRepository {
    private val logger = KotlinLogging.logger {}

    private fun getUserCollection(): MongoCollection<Document> =
        mongoClient.getDatabase(DATABASE).getCollection<Document>("discord_db_user")

    override fun getAllUsers(): Map<String, UserInDiscord> =
        getUserCollection().find().toList().map { it.toUserInDiscord() }.associateBy { it.userId }

    override fun getUserInDiscord(userId: String): UserInDiscord? =
        getUserCollection().find(eq("userId", userId)).firstOrNull()?.toUserInDiscord()

    override fun getUsersByUsernamePrefix(prefix: String): List<UserInDiscord> =
        getUserCollection().find(regex("username", "^" + Pattern.quote(prefix), "i")).toList().map {
            it.toUserInDiscord()
        }

    override fun saveUserInDiscord(user: UserInDiscord) {
        val collection = getUserCollection()

        if (getUserInDiscord(user.userId) == null) {
            collection.insertOne(user.toDocument())
            logger.info { "Saved new user: ${user.username}#${user.discriminator}" }
        } else {
            collection.updateOne(
                eq("userId", user.userId),
                combine(set("username", user.username), set("discriminator", user.discriminator)),
            )
            logger.info { "Updated user: ${user.username}#${user.discriminator}" }
        }
    }

    override fun removeUserInDiscord(user: UserInDiscord) {
        val collection = getUserCollection()
        collection.deleteOne(eq("userId", user.userId))
        logger.info { "Deleting new user: ${user.username}#${user.discriminator}" }
    }
}

private fun UserInDiscord.toDocument(): Document =
    Document()
        .append("discriminator", discriminator)
        .append("userId", userId)
        .append("username", username)

private fun Document.toUserInDiscord() =
    UserInDiscord(
        discriminator = text("discriminator"),
        userId = text("userId"),
        username = text("username"),
    )
