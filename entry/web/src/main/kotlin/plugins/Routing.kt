package com.lurkerbot.web.plugins

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.http.content.*
import io.ktor.server.plugins.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Application.configureRouting() {
    install(StatusPages) {
        exception<AuthenticationException> { call, _ -> call.respond(HttpStatusCode.Unauthorized) }
        exception<AuthorizationException> { call, _ -> call.respond(HttpStatusCode.Forbidden) }
        // The visitor's mistake, such as a malformed URL, so it isn't logged as a failure
        exception<BadRequestException> { call, _ -> call.respond(HttpStatusCode.BadRequest) }
        exception<Throwable> { call, ex ->
            call.application.log.error("Request failed: ${call.request.path()}", ex)
            call.respondText(ex.message.orEmpty(), status = HttpStatusCode.InternalServerError)
        }
    }

    routing { staticResources("/static", "static") }
}

class AuthenticationException : RuntimeException()

class AuthorizationException : RuntimeException()
