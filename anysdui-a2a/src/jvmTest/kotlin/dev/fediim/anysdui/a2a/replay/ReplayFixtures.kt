package dev.fediim.anysdui.a2a.replay

import dev.fediim.anysdui.a2a.A2aSession
import dev.fediim.anysdui.a2a.FakeA2aAgent
import dev.fediim.anysdui.a2a.model.A2aJson
import dev.fediim.anysdui.a2a.model.decodeA2uiPayload
import dev.fediim.anysdui.a2a.respondSse
import io.ktor.http.ContentType
import io.ktor.server.response.respondText
import java.io.File
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * One recorded conversation: [variant] ("" without a suffix) of the folder named [dir], with its
 * [exchanges] in `NN` order.
 */
class ReplayConversation(
    val dir: String,
    val variant: String,
    val card: JsonObject,
    val exchanges: List<ReplayExchange>,
)

/** One JSON-RPC call: the request the client is expected to send, and the recorded answer. */
class ReplayExchange(val fileStem: String, val request: JsonObject, val response: ReplayResponse)

/** A recorded answer: an SSE stream of JSON-RPC responses, or one JSON body. */
sealed interface ReplayResponse {
    class Sse(val events: List<JsonObject>) : ReplayResponse

    class Json(val body: JsonObject) : ReplayResponse
}

/**
 * The replayable conversations of a folder; [excluded] maps a variant to `"<first non-valid file>:
 * <verdict>"`.
 */
class ReplaySelection(val included: List<ReplayConversation>, val excluded: Map<String, String>)

private val fileGrammar =
    Regex(
        """^(\d{2})-([a-z0-9-]+?)(?:\.([a-z0-9-]+))?\.(request\.json|sse\.jsonl|response\.json)$"""
    )

private const val CARD_FILE = "00-agent-card.json"

/**
 * Loads the conversations in [dir] (grammar: `contract/fixtures/a2a/spec-derived-1.0/README.md`);
 * other files are ignored. [Invariant] With a `validation.json`, a variant is included only when
 * every response is `valid` and every request `valid` or `n/a…`; a file it does not list excludes
 * its variant (plan L3). Without one, every variant is included. Throws on a missing card, an
 * unpaired request or response, or an `.sse.jsonl` without a leading `_headers` record.
 */
fun loadReplay(dir: File): ReplaySelection {
    val cardFile = File(dir, CARD_FILE)
    require(cardFile.isFile) { "$dir has no $CARD_FILE" }
    val card = parse(cardFile.readText())
    val verdicts =
        File(dir, "validation.json")
            .takeIf { it.isFile }
            ?.let { file ->
                parse(file.readText()).getValue("files").jsonObject.mapValues { (_, v) ->
                    v.jsonObject["verdict"]?.jsonPrimitive?.contentOrNull.orEmpty()
                }
            }
    val matched =
        dir.listFiles().orEmpty().mapNotNull { file ->
            fileGrammar.matchEntire(file.name)?.let { file to it }
        }
    val included = mutableListOf<ReplayConversation>()
    val excluded = sortedMapOf<String, String>()
    for ((variant, files) in matched.groupBy { (_, m) -> m.groupValues[3] }.toSortedMap()) {
        val invalid = verdicts?.let { v ->
            files
                .map { it.first.name }
                .sorted()
                .firstOrNull { name ->
                    val verdict = v[name].orEmpty()
                    verdict != "valid" &&
                        !(name.endsWith(".request.json") && verdict.startsWith("n/a"))
                }
                ?.let { "$it: ${v[it] ?: "no verdict"}" }
        }
        if (invalid != null) {
            excluded[variant] = invalid
            continue
        }
        val byStem =
            files.groupBy { (_, m) -> "${m.groupValues[1]}-${m.groupValues[2]}" }.toSortedMap()
        val exchanges = byStem.map { (stem, pair) ->
            val request =
                pair.singleOrNull { (_, m) -> m.groupValues[4] == "request.json" }?.first
                    ?: error("$dir: $stem has no request file")
            val response =
                pair.singleOrNull { (_, m) -> m.groupValues[4] != "request.json" }?.first
                    ?: error("$dir: $stem has no response file")
            ReplayExchange(
                request.nameWithoutExtension.removeSuffix(".request"),
                parse(request.readText()),
                readResponse(response),
            )
        }
        included += ReplayConversation(dir.name, variant, card, exchanges)
    }
    return ReplaySelection(included, excluded)
}

private fun readResponse(file: File): ReplayResponse =
    if (file.name.endsWith(".sse.jsonl")) {
        val lines = file.readLines().filter { it.isNotBlank() }.map(::parse)
        require(lines.firstOrNull()?.containsKey("_headers") == true) {
            "${file.name}: first record must be _headers"
        }
        ReplayResponse.Sse(lines.drop(1))
    } else {
        ReplayResponse.Json(parse(file.readText()))
    }

private fun parse(text: String): JsonObject = A2aJson.parseToJsonElement(text).jsonObject

/**
 * Replaces [agent]'s card (JSONRPC URL pointed at the agent) and script: the n-th request gets the
 * n-th recorded response, re-enveloped for the live id; a request past the script gets the
 * default 500. [Anti-Pattern] Serving on an agent that already received requests: exchanges are
 * indexed from its first request.
 */
fun ReplayConversation.serveOn(agent: FakeA2aAgent) {
    val cardText = pointedAt(agent.rpcUrl).toString()
    agent.card = { respondText(cardText, ContentType.Application.Json) }
    val unscripted = agent.rpc
    agent.rpc = { request ->
        val exchange = exchanges.getOrNull(agent.requests.size - 1)
        when (val response = exchange?.response) {
            null -> unscripted(request)
            is ReplayResponse.Sse ->
                respondSse(response.events.map { it.withId(request.id).toString() })
            is ReplayResponse.Json ->
                respondText(
                    response.body.withId(request.id).toString(),
                    ContentType.Application.Json,
                )
        }
    }
}

private fun ReplayConversation.pointedAt(rpcUrl: String): JsonObject {
    val interfaces =
        card["supportedInterfaces"] as? JsonArray
            ?: return JsonObject(card + ("url" to JsonPrimitive(rpcUrl)))
    val rewritten = interfaces.map { entry ->
        val o = entry.jsonObject
        if (o["protocolBinding"]?.jsonPrimitive?.contentOrNull == "JSONRPC")
            JsonObject(o + ("url" to JsonPrimitive(rpcUrl)))
        else o
    }
    return JsonObject(card + ("supportedInterfaces" to JsonArray(rewritten)))
}

private fun JsonObject.withId(id: JsonElement) = JsonObject(this + ("id" to id))

/**
 * Makes [session] send this exchange's recorded request: a text part through `sendText`, an A2UI
 * part through `sendA2ui` (plan L6). Fails on any other method or part mix, rather than skipping
 * the step (plan L11).
 */
fun ReplayExchange.drive(session: A2aSession) {
    val method = request.getValue("method").jsonPrimitive.content
    check(method == "message/stream" || method == "SendStreamingMessage") {
        "unsupported replay step: $fileStem"
    }
    val part =
        request
            .getValue("params")
            .jsonObject
            .getValue("message")
            .jsonObject
            .getValue("parts")
            .jsonArray
            .singleOrNull()
            ?.jsonObject ?: error("unsupported replay step: $fileStem")
    when {
        "text" in part -> session.sendText(part.getValue("text").jsonPrimitive.content)
        "data" in part ->
            session.sendA2ui(decodeA2uiPayload(part.getValue("data")).map { it.getOrThrow() })
        else -> error("unsupported replay step: $fileStem")
    }
}

/**
 * Drops the fields the client generates fresh or fills from the renderer: `id`, `messageId`,
 * message `metadata` (#349 plan L4), and the `timestamp` of every A2UI `action` in the message's
 * data parts, which a click stamps with the current time (#436 task 3).
 */
fun normalisedRequest(body: JsonObject): JsonObject {
    val params = body.getValue("params").jsonObject
    val message = params.getValue("message").jsonObject
    val parts =
        message["parts"]?.jsonArray?.map { part -> withoutActionTimestamps(part.jsonObject) }
    val normalisedMessage =
        JsonObject(
            message - "messageId" - "metadata" +
                (parts?.let { mapOf("parts" to JsonArray(it)) } ?: emptyMap())
        )
    return JsonObject(
        body - "id" + ("params" to JsonObject(params + ("message" to normalisedMessage)))
    )
}

private fun withoutActionTimestamps(part: JsonObject): JsonObject {
    fun strip(payload: JsonElement): JsonElement =
        when (payload) {
            is JsonArray -> JsonArray(payload.map(::strip))
            is JsonObject -> {
                val action = payload["action"] as? JsonObject
                if (action == null) payload
                else JsonObject(payload + ("action" to JsonObject(action - "timestamp")))
            }
            else -> payload
        }
    val data = part["data"] ?: return part
    return JsonObject(part + ("data" to strip(data)))
}
