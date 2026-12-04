package dev.fediim.anysdui.a2a

import dev.fediim.anysdui.a2a.model.A2aJson
import dev.fediim.anysdui.a2a.model.A2aMethodsV03
import dev.fediim.anysdui.a2a.model.A2aMethodsV10
import dev.fediim.anysdui.a2a.model.ArtifactV03
import dev.fediim.anysdui.a2a.model.ArtifactV10
import dev.fediim.anysdui.a2a.model.CancelTaskRequestV10
import dev.fediim.anysdui.a2a.model.MessageSendParamsV03
import dev.fediim.anysdui.a2a.model.MessageV03
import dev.fediim.anysdui.a2a.model.MessageV10
import dev.fediim.anysdui.a2a.model.PartV03
import dev.fediim.anysdui.a2a.model.PartV10
import dev.fediim.anysdui.a2a.model.ResultV03
import dev.fediim.anysdui.a2a.model.RoleV03
import dev.fediim.anysdui.a2a.model.RoleV10
import dev.fediim.anysdui.a2a.model.SendMessageRequestV10
import dev.fediim.anysdui.a2a.model.StreamResponseV10
import dev.fediim.anysdui.a2a.model.SubscribeToTaskRequestV10
import dev.fediim.anysdui.a2a.model.TaskArtifactUpdateEventV03
import dev.fediim.anysdui.a2a.model.TaskIdParamsV03
import dev.fediim.anysdui.a2a.model.TaskStateV03
import dev.fediim.anysdui.a2a.model.TaskStateV10
import dev.fediim.anysdui.a2a.model.TaskStatusUpdateEventV03
import dev.fediim.anysdui.a2a.model.TaskV03
import dev.fediim.anysdui.a2a.model.TaskV10
import dev.fediim.anysdui.a2a.model.a2uiPartV10
import dev.fediim.anysdui.a2a.model.a2uiPartsV03
import dev.fediim.anysdui.a2a.model.isA2uiPart
import dev.fediim.anysdui.protocol.A2uiMessage
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Where a part was read from; decides the ADK duplicate rule (plan L6). */
internal enum class PartSource {
    MESSAGE,
    STATUS,
    ARTIFACT,
}

internal enum class PartKind {
    TEXT,
    A2UI,
}

/** A text part ([text]) or an A2UI data part ([data], still undecoded). */
internal class WirePart(val kind: PartKind, val text: String? = null, val data: JsonElement? = null)

/**
 * One unit of a JSON-RPC result, version-neutral. [snapshot] marks a whole Task object, whose parts
 * a resubscribe skips (plan L14); [final] is 0.3's `final` flag.
 */
internal class StreamItem(
    val taskId: String?,
    val contextId: String?,
    val state: A2aTaskState?,
    val parts: List<WirePart>,
    val source: PartSource,
    val snapshot: Boolean = false,
    val final: Boolean = false,
)

/**
 * The per-version JSON-RPC mapping of one session: method names, params, and results turned into
 * [StreamItem]s.
 *
 * [Invariant] Only agent-role messages yield parts; user-role echoes and task `history` are never
 * read. A message or artifact with more than `maxPartsPerMessage` parts throws `TOO_MANY_PARTS`.
 */
internal sealed class A2aWire(val version: A2aVersion, val maxParts: Int) {
    abstract val streamMethod: String
    abstract val resubscribeMethod: String
    abstract val cancelMethod: String
    abstract val extendedCardMethod: String

    abstract fun sendParams(
        messageId: String,
        contextId: String?,
        taskId: String?,
        texts: List<String>,
        a2ui: List<A2uiMessage>,
        metadata: JsonObject,
    ): JsonElement

    abstract fun resubscribeParams(taskId: String): JsonElement

    abstract fun cancelParams(taskId: String): JsonElement

    /** The params of the extended-card call, or null when the version sends none (0.3). */
    abstract fun extendedCardParams(): JsonElement?

    /**
     * Items of one streaming result; throws `SerializationException` or `IllegalArgumentException`
     * when malformed.
     */
    abstract fun decodeResult(result: JsonElement): List<StreamItem>

    /** The state of the Task a cancel call returns. */
    abstract fun decodeCancelled(result: JsonElement): A2aTaskState

    protected fun <T> checkedParts(parts: List<T>): List<T> {
        if (parts.size > maxParts)
            throw A2aException(A2aErrorKind.TOO_MANY_PARTS, "${parts.size} parts, over $maxParts")
        return parts
    }
}

internal class A2aWireV03(maxParts: Int) : A2aWire(A2aVersion.V0_3, maxParts) {
    override val streamMethod = A2aMethodsV03.STREAM_MESSAGE
    override val resubscribeMethod = A2aMethodsV03.RESUBSCRIBE
    override val cancelMethod = A2aMethodsV03.CANCEL_TASK
    override val extendedCardMethod = A2aMethodsV03.GET_AUTHENTICATED_EXTENDED_CARD

    override fun sendParams(
        messageId: String,
        contextId: String?,
        taskId: String?,
        texts: List<String>,
        a2ui: List<A2uiMessage>,
        metadata: JsonObject,
    ): JsonElement {
        val parts: List<PartV03> = texts.map { PartV03.Text(it) } + a2uiPartsV03(a2ui)
        val message =
            MessageV03(messageId, RoleV03.USER, parts, contextId, taskId, metadata = metadata)
        return A2aJson.encodeToJsonElement(
            MessageSendParamsV03.serializer(),
            MessageSendParamsV03(message),
        )
    }

    override fun resubscribeParams(taskId: String): JsonElement =
        A2aJson.encodeToJsonElement(TaskIdParamsV03.serializer(), TaskIdParamsV03(taskId))

    override fun cancelParams(taskId: String): JsonElement = resubscribeParams(taskId)

    override fun extendedCardParams(): JsonElement? = null

    override fun decodeResult(result: JsonElement): List<StreamItem> =
        when (val decoded = A2aJson.decodeFromJsonElement(ResultV03.serializer(), result)) {
            is MessageV03 -> listOfNotNull(messageItem(decoded))
            is TaskV03 ->
                listOf(
                    StreamItem(
                        decoded.id,
                        decoded.contextId,
                        decoded.status.state.toA2a(),
                        decoded.status.message?.agentParts().orEmpty(),
                        PartSource.STATUS,
                        snapshot = true,
                    )
                ) +
                    decoded.artifacts.orEmpty().map {
                        artifactItem(it, decoded.id, decoded.contextId)
                    }
            is TaskStatusUpdateEventV03 ->
                listOf(
                    StreamItem(
                        decoded.taskId,
                        decoded.contextId,
                        decoded.status.state.toA2a(),
                        decoded.status.message?.agentParts().orEmpty(),
                        PartSource.STATUS,
                        final = decoded.final,
                    )
                )
            is TaskArtifactUpdateEventV03 ->
                listOf(artifactItem(decoded.artifact, decoded.taskId, decoded.contextId))
        }

    override fun decodeCancelled(result: JsonElement): A2aTaskState =
        A2aJson.decodeFromJsonElement(TaskV03.serializer(), result).status.state.toA2a()

    private fun messageItem(message: MessageV03): StreamItem? =
        if (message.role == RoleV03.USER) {
            null
        } else {
            StreamItem(
                message.taskId,
                message.contextId,
                null,
                message.agentParts(),
                PartSource.MESSAGE,
            )
        }

    private fun artifactItem(artifact: ArtifactV03, taskId: String, contextId: String) =
        StreamItem(
            taskId,
            contextId,
            null,
            checkedParts(artifact.parts).mapNotNull { it.toWire() },
            PartSource.ARTIFACT,
        )

    private fun MessageV03.agentParts(): List<WirePart> =
        if (role == RoleV03.USER) emptyList() else checkedParts(parts).mapNotNull { it.toWire() }

    private fun PartV03.toWire(): WirePart? =
        when {
            this is PartV03.Text -> WirePart(PartKind.TEXT, text = text)
            this is PartV03.Data && isA2uiPart() -> WirePart(PartKind.A2UI, data = data)
            else -> null
        }

    private fun TaskStateV03.toA2a(): A2aTaskState =
        when (this) {
            TaskStateV03.SUBMITTED -> A2aTaskState.SUBMITTED
            TaskStateV03.WORKING -> A2aTaskState.WORKING
            TaskStateV03.INPUT_REQUIRED -> A2aTaskState.INPUT_REQUIRED
            TaskStateV03.AUTH_REQUIRED -> A2aTaskState.AUTH_REQUIRED
            TaskStateV03.COMPLETED -> A2aTaskState.COMPLETED
            TaskStateV03.CANCELED -> A2aTaskState.CANCELED
            TaskStateV03.FAILED -> A2aTaskState.FAILED
            TaskStateV03.REJECTED -> A2aTaskState.REJECTED
            TaskStateV03.UNKNOWN -> A2aTaskState.UNKNOWN
        }
}

internal class A2aWireV10(maxParts: Int, private val tenant: String?) :
    A2aWire(A2aVersion.V1_0, maxParts) {
    override val streamMethod = A2aMethodsV10.SEND_STREAMING_MESSAGE
    override val resubscribeMethod = A2aMethodsV10.SUBSCRIBE_TO_TASK
    override val cancelMethod = A2aMethodsV10.CANCEL_TASK
    override val extendedCardMethod = A2aMethodsV10.GET_EXTENDED_AGENT_CARD

    override fun sendParams(
        messageId: String,
        contextId: String?,
        taskId: String?,
        texts: List<String>,
        a2ui: List<A2uiMessage>,
        metadata: JsonObject,
    ): JsonElement {
        val parts =
            texts.map { PartV10(text = it) } +
                listOfNotNull(a2ui.takeIf { it.isNotEmpty() }?.let(::a2uiPartV10))
        val message =
            MessageV10(messageId, RoleV10.ROLE_USER, parts, contextId, taskId, metadata = metadata)
        return A2aJson.encodeToJsonElement(
            SendMessageRequestV10.serializer(),
            SendMessageRequestV10(message, tenant = tenant),
        )
    }

    override fun resubscribeParams(taskId: String): JsonElement =
        A2aJson.encodeToJsonElement(
            SubscribeToTaskRequestV10.serializer(),
            SubscribeToTaskRequestV10(taskId, tenant),
        )

    override fun cancelParams(taskId: String): JsonElement =
        A2aJson.encodeToJsonElement(
            CancelTaskRequestV10.serializer(),
            CancelTaskRequestV10(taskId, tenant = tenant),
        )

    override fun extendedCardParams(): JsonElement = buildJsonObject {
        tenant?.let { put("tenant", it) }
    }

    override fun decodeResult(result: JsonElement): List<StreamItem> {
        val response = A2aJson.decodeFromJsonElement(StreamResponseV10.serializer(), result)
        val members =
            listOfNotNull(
                response.task,
                response.message,
                response.statusUpdate,
                response.artifactUpdate,
            )
        if (members.size != 1) {
            throw A2aException(
                A2aErrorKind.MALFORMED,
                "a StreamResponse must set exactly one member, not ${members.size}",
            )
        }
        response.message?.let {
            return listOfNotNull(messageItem(it))
        }
        response.task?.let { task ->
            return taskItems(task)
        }
        response.statusUpdate?.let { event ->
            return listOf(
                StreamItem(
                    event.taskId,
                    event.contextId,
                    event.status.state.toA2a(),
                    event.status.message?.agentParts().orEmpty(),
                    PartSource.STATUS,
                )
            )
        }
        val event = response.artifactUpdate!!
        return listOf(artifactItem(event.artifact, event.taskId, event.contextId))
    }

    override fun decodeCancelled(result: JsonElement): A2aTaskState =
        A2aJson.decodeFromJsonElement(TaskV10.serializer(), result).status.state.toA2a()

    private fun taskItems(task: TaskV10): List<StreamItem> =
        listOf(
            StreamItem(
                task.id,
                task.contextId,
                task.status.state.toA2a(),
                task.status.message?.agentParts().orEmpty(),
                PartSource.STATUS,
                snapshot = true,
            )
        ) + task.artifacts.orEmpty().map { artifactItem(it, task.id, task.contextId) }

    private fun messageItem(message: MessageV10): StreamItem? =
        if (message.role == RoleV10.ROLE_USER) {
            null
        } else {
            StreamItem(
                message.taskId,
                message.contextId,
                null,
                message.agentParts(),
                PartSource.MESSAGE,
            )
        }

    private fun artifactItem(artifact: ArtifactV10, taskId: String, contextId: String?) =
        StreamItem(
            taskId,
            contextId,
            null,
            checkedParts(artifact.parts).mapNotNull { it.toWire() },
            PartSource.ARTIFACT,
        )

    private fun MessageV10.agentParts(): List<WirePart> =
        if (role == RoleV10.ROLE_USER) emptyList()
        else checkedParts(parts).mapNotNull { it.toWire() }

    private fun PartV10.toWire(): WirePart? =
        when {
            text != null -> WirePart(PartKind.TEXT, text = text)
            isA2uiPart() -> WirePart(PartKind.A2UI, data = data)
            else -> null
        }

    private fun TaskStateV10.toA2a(): A2aTaskState =
        when (this) {
            TaskStateV10.TASK_STATE_SUBMITTED -> A2aTaskState.SUBMITTED
            TaskStateV10.TASK_STATE_WORKING -> A2aTaskState.WORKING
            TaskStateV10.TASK_STATE_INPUT_REQUIRED -> A2aTaskState.INPUT_REQUIRED
            TaskStateV10.TASK_STATE_AUTH_REQUIRED -> A2aTaskState.AUTH_REQUIRED
            TaskStateV10.TASK_STATE_COMPLETED -> A2aTaskState.COMPLETED
            TaskStateV10.TASK_STATE_CANCELED -> A2aTaskState.CANCELED
            TaskStateV10.TASK_STATE_FAILED -> A2aTaskState.FAILED
            TaskStateV10.TASK_STATE_REJECTED -> A2aTaskState.REJECTED
            TaskStateV10.TASK_STATE_UNSPECIFIED -> A2aTaskState.UNKNOWN
        }
}
