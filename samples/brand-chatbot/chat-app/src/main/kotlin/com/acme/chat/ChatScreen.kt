package com.acme.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.acme.sdui.AcmeTheme
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.validation.ComponentNode

/** The conversation inside the brand theme: bubbles, inline surfaces, and an input row. */
@Composable
fun ChatScreen(client: ChatClient) {
    var draft by remember { mutableStateOf("") }
    val loadingSlot: @Composable (String) -> Unit = remember {
        { id -> BasicText("Loading $id...") }
    }
    val errorSlot: @Composable (ComponentNode, Throwable) -> Unit = remember {
        { node, _ -> BasicText("Could not draw ${node.id}") }
    }
    AcmeTheme {
        Column(Modifier.fillMaxSize().padding(12.dp)) {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(client.messages) { message ->
                    when (message) {
                        is ChatMessage.FromUser ->
                            Bubble(message.text, Color(0xFFFFD9C7), Alignment.End)
                        is ChatMessage.FromBot ->
                            Bubble(message.text, Color(0xFFEFEFEF), Alignment.Start)
                        is ChatMessage.BotSurface ->
                            SduiSurface(
                                host = client.host,
                                surfaceId = message.surfaceId,
                                renderer = checkNotNull(client.host.registeredRenderer),
                                errorComponent = errorSlot,
                                loadingComponent = loadingSlot,
                            )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(draft, { draft = it }, Modifier.weight(1f).padding(8.dp))
                BasicText(
                    "Send",
                    Modifier.clickable {
                            if (draft.isNotBlank()) client.sendUserText(draft)
                            draft = ""
                        }
                        .padding(8.dp),
                )
            }
        }
    }
}

@Composable
private fun Bubble(text: String, color: Color, side: Alignment.Horizontal) {
    Box(
        Modifier.fillMaxWidth(),
        contentAlignment =
            if (side == Alignment.End) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        BasicText(text, Modifier.clip(RoundedCornerShape(16.dp)).background(color).padding(12.dp))
    }
}
