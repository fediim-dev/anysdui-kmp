package com.acme.chat.agent

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal const val DEFAULT_CLAUDE_MODEL = "claude-haiku-5-5"
private const val MESSAGES_URL = "https://api.anthropic.com/v1/messages"
private const val ANTHROPIC_VERSION = "2026-10-21"
private const val MAX_TOKENS = 4096
private const val ATTEMPTS = 3

/** A failed Messages call; the message holds the HTTP status only, never a key or a body. */
class ClaudeException(message: String) : RuntimeException(message)

/**
 * A model that calls the Anthropic Messages API through [client]: `POST /v1/messages` with the key
 * in `x-api-key`; the answer is the text blocks of `content`, joined.
 *
 * A network fault, HTTP 429 and HTTP 5xx are tried up to three times; any other non-2xx answer
 * throws [ClaudeException] at once.
 */
fun claudeModel(apiKey: String, modelId: String, client: HttpClient): ChatModel =
    { systemPrompt, turns ->
        val body = buildJsonObject {
            put("model", modelId)
            put("max_tokens", MAX_TOKENS)
            put("system", systemPrompt)
            put(
                "messages",
                buildJsonArray {
                    turns.forEach { turn ->
                        add(
                            buildJsonObject {
                                put("role", turn.role.name.lowercase())
                                put("content", turn.text)
                            }
                        )
                    }
                },
            )
        }
            .toString()
        textOf(callWithRetry(client, apiKey, body))
    }

private suspend fun callWithRetry(client: HttpClient, apiKey: String, body: String): String {
    var failure: Exception? = null
    for (attempt in 1..ATTEMPTS) {
        try {
            val response =
                client.post(MESSAGES_URL) {
                    header("x-api-key", apiKey)
                    header("anthropic-version", ANTHROPIC_VERSION)
                    contentType(ContentType.Application.Json)
                    setBody(body)
                }
            if (response.status.isSuccess()) return response.bodyAsText()
            failure = ClaudeException("Claude answered HTTP ${response.status.value}")
            val retryable = response.status.value == 429 || response.status.value >= 500
            if (!retryable) break
        } catch (e: IOException) {
            failure = ClaudeException("Claude could not be reached: ${e::class.simpleName}")
        }
        if (attempt < ATTEMPTS) delay(500L * attempt)
    }
    throw failure!!
}

private fun textOf(responseBody: String): String {
    val content: JsonArray = Json.parseToJsonElement(responseBody).jsonObject["content"]!!.jsonArray
    return content
        .map { it.jsonObject }
        .filter { it["type"]?.jsonPrimitive?.content == "text" }
        .joinToString("") { it["text"]!!.jsonPrimitive.content }
}

/** The model the agent talks to, and a line that says which one it is (never the key). */
class ModelChoice(val description: String, val model: ChatModel)

/**
 * Claude when `ANTHROPIC_API_KEY` is set and not blank in [env] (the model is `AI_CLAUDE_MODEL`, or
 * `claude-haiku-5-5`), else the scripted model, which needs no network and no key.
 */
fun selectModel(
    env: Map<String, String>,
    newClient: () -> HttpClient = {
        HttpClient(OkHttp) {
            install(HttpTimeout) {
                connectTimeoutMillis = 10_000
                socketTimeoutMillis = 90_000
                requestTimeoutMillis = 90_000
            }
        }
    },
): ModelChoice {
    val apiKey = env["ANTHROPIC_API_KEY"]
    if (apiKey.isNullOrBlank()) return ModelChoice("scripted model", scriptedModel())
    val modelId = env["AI_CLAUDE_MODEL"]?.takeIf { it.isNotBlank() } ?: DEFAULT_CLAUDE_MODEL
    return ModelChoice("Claude model $modelId", claudeModel(apiKey, modelId, newClient()))
}
