package dev.fediim.anysdui.runtime

/** The diagnostics line for a throwable caught while applying; names its class, never its text. */
internal fun drainFailureLine(failure: Throwable): String =
    "AnySDUI: applying a message threw ${failure::class.simpleName ?: "a throwable"}; the waiting messages are still applied."

/** The text of the `MESSAGES_REFUSED` error for [count] messages refused at the inbox bound. */
internal fun waitingMessagesRefused(count: Int): String =
    "AnySDUI: SurfaceHost has ${SurfaceHost.MAX_WAITING_MESSAGES} messages waiting to be applied; $count message(s) were refused and not applied."
