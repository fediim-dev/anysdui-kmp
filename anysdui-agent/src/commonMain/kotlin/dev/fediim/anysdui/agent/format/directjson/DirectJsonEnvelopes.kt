package dev.fediim.anysdui.agent.format.directjson

internal const val PROMPT_HEAD =
    "To show or change user interface, write A2UI JSON between <a2ui-json> and </a2ui-json>: " +
        "one message object or a JSON array of messages. Text outside the tags is shown to the user as text. " +
        "Use only the components, properties and functions of the catalogs below.\n" +
        "Messages you may write:\n"

/**
 * In the order they are printed; a line names no other message, so leaving one out removes its
 * name.
 */
internal val PROMPT_ENVELOPES: Map<String, String> =
    linkedMapOf(
        "createSurface" to
            "createSurface opens a surface that uses one catalog: " +
                """{"version":"1.0","createSurface":{"surfaceId":"<surface id>","catalogId":"<catalog id>"}}""",
        "updateComponents" to
            "updateComponents adds or replaces components of a surface; one component has " +
                "the id \"root\" and a component names its children by id: " +
                """{"version":"1.0","updateComponents":{"surfaceId":"<surface id>","components":[""" +
                """{"id":"root","component":"<component name>","<property>":"<value>"}]}}""",
        "updateDataModel" to
            "updateDataModel sets one value of a surface's data model; write path before value: " +
                """{"version":"1.0","updateDataModel":{"surfaceId":"<surface id>","path":"/<pointer>","value":"<any JSON>"}}""",
        "deleteSurface" to
            "deleteSurface removes a surface: " +
                """{"version":"1.0","deleteSurface":{"surfaceId":"<surface id>"}}""",
    )
