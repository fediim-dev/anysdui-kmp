package com.acme.sdui

import androidx.compose.runtime.Composable

/** The one theme entry point of this module; the chat app wraps its conversation in it. */
@Composable
fun AcmeTheme(content: @Composable () -> Unit) {
    com.acme.ds.AcmeTheme(content = content)
}
