package com.acme.chat

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val catalog = assets.open("catalog.json").bufferedReader().use { it.readText() }
        val types = assets.open("anysdui_types.brand.json").bufferedReader().use { it.readText() }
        val basicCatalog =
            assets.open("compose-basic-catalog.json").bufferedReader().use { it.readText() }
        val client = ChatClient(catalog, types, basicCatalog, lifecycleScope)
        client.connect()
        setContent { ChatScreen(client) }
    }
}
