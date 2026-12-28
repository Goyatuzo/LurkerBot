package com.lurkerbot.web.routes

import com.lurkerbot.core.discordUser.UserService
import com.lurkerbot.core.gameTime.GameTimeService
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import java.time.LocalDateTime

fun Application.configureUserResource(gameTimeService: GameTimeService, userService: UserService) {
    routing {
        get("/api/users") {
            val query = call.request.queryParameters["query"].orEmpty()
            call.respond(userService.suggestUsers(query).map { it.displayName }.distinct())
        }

        get("/api/user/{discordUserId}") {
            val discordUserId = call.parameters["discordUserId"]

            if (discordUserId == null) {
                call.respond(HttpStatusCode.NotFound)
            } else {
                call.respond(
                    gameTimeService.getTimesForDiscordUserById(
                        discordUserId,
                        LocalDateTime.now().minusWeeks(2),
                    ),
                )
            }
        }

        get("/api/user/{discordUserId}/{gameName}") {
            val discordUserId = call.parameters["discordUserId"]
            val gameName = call.parameters["gameName"]

            if (discordUserId.isNullOrEmpty() || gameName.isNullOrEmpty()) {
                call.respond(HttpStatusCode.NotFound)
            } else {
                call.respond(
                    gameTimeService.getTimesForDiscordUserByIdAndGame(
                        discordUserId,
                        gameName,
                        LocalDateTime.now().minusWeeks(2),
                    ),
                )
            }
        }
    }
}
