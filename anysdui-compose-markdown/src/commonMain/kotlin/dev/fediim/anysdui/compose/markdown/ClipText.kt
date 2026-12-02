package dev.fediim.anysdui.compose.markdown

import androidx.compose.ui.platform.ClipEntry

/**
 * A clipboard entry holding only [text] as plain text.
 *
 * [Invariant] Pure: it builds the entry and touches no clipboard. Each target uses the plain-text
 * constructor Compose Multiplatform offers there.
 */
internal expect fun plainTextClipEntry(text: String): ClipEntry
