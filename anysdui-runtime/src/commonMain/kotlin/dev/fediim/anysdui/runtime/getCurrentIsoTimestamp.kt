package dev.fediim.anysdui.runtime

/**
 * Returns the current UTC system time formatted in ISO-8601 string representation.
 *
 * [Invariant] On every target the value is `yyyy-MM-ddTHH:mm:ss`, an optional fraction of a second,
 * then `Z`, in ASCII digits whatever the device locale; the number of fraction digits differs by
 * target (none on iOS, three on Android, JS and Wasm, and zero, three, six or nine on the JVM).
 */
public expect fun getCurrentIsoTimestamp(): String
