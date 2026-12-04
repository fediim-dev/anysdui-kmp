package dev.fediim.anysdui.processor.scan

// Identifier casing shared by the scan and emit phases.

internal fun String.toLowerCamel(): String {
    if (this.isEmpty()) return this
    if (this.contains("_")) {
        val parts = this.split("_")
        return parts.first().lowercase() +
            parts.drop(1).joinToString("") {
                it.lowercase().replaceFirstChar { c -> c.uppercase() }
            }
    }
    if (this.all { it.isUpperCase() }) {
        return this.lowercase()
    }
    return this.replaceFirstChar { it.lowercase() }
}
