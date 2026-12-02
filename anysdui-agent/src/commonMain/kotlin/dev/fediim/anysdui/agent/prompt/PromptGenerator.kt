package dev.fediim.anysdui.agent.prompt

/**
 * Renders the system prompt snippet of one inference format: its instructions, the active catalogs
 * and the examples.
 *
 * What a generator is built from belongs to its format's constructor; application code only renders
 * it.
 */
fun interface PromptGenerator {
    /** The snippet only: the caller adds its own role and workflow text before and after it. */
    fun generate(): String
}
