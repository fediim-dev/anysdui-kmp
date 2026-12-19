package dev.fediim.anysdui.compose.threed

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import dev.fediim.anysdui.validation.ModelSourcePolicy
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals

/** #1733: with no [LocalModelSourcePolicy] installed `Model3D` refuses every source. */
@OptIn(ExperimentalTestApi::class)
class Model3DDefaultPolicyTest {

    private val hits = ConcurrentHashMap<String, AtomicInteger>()

    private fun hitsOn(path: String) = hits[path]?.get() ?: 0

    private fun server() = startTestServerWithRetry {
        routing {
            for (path in listOf("/t1-none.glb", "/t1-control.glb")) {
                get(path) {
                    hits.computeIfAbsent(path) { AtomicInteger() }.incrementAndGet()
                    call.respond(HttpStatusCode.NotFound)
                }
            }
        }
    }

    @Test
    fun withNoPolicyInstalledNothingIsFetchedAndTheLoadIsRefused() {
        server().use { started ->
            var errors = 0
            runComposeUiTest {
                setContent {
                    CompositionLocalProvider(LocalModelAssetLoader provides ModelAssetLoader()) {
                        Model3D(
                            src = "http://127.0.0.1:${started.port}/t1-none.glb",
                            onLoadError = { errors++ },
                        )
                    }
                }
                waitForIdle()

                onNodeWithText("model source scheme 'http' is not allowed", substring = true)
                    .assertExists()
                assertEquals(1, errors)
                assertEquals(0, hitsOn("/t1-none.glb"))
            }
        }
    }

    @Test
    fun withNoPolicyAnHttpsSourceIsRefusedForItsOrigin() = runComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalModelAssetLoader provides ModelAssetLoader()) {
                Model3D(src = "https://models.example.com/t1-https.glb")
            }
        }
        waitForIdle()

        onNodeWithText(
                "no model origin is allowlisted, so every model source is refused",
                substring = true,
            )
            .assertExists()
    }

    @Test
    fun controlAnOptedInPolicyFetchesUnderTheSameWait() {
        server().use { started ->
            runComposeUiTest {
                setContent {
                    CompositionLocalProvider(
                        LocalModelAssetLoader provides ModelAssetLoader(),
                        LocalModelSourcePolicy provides
                            ModelSourcePolicy(
                                allowedOrigins = setOf("127.0.0.1"),
                                allowedSchemes = setOf("http", "https"),
                            ),
                    ) {
                        Model3D(src = "http://127.0.0.1:${started.port}/t1-control.glb")
                    }
                }
                waitForIdle()
                // The request leaves on the loader's own dispatcher, so wait for it to land.
                waitUntil(timeoutMillis = 5_000) { hitsOn("/t1-control.glb") >= 1 }

                assertEquals(1, hitsOn("/t1-control.glb"))
            }
        }
    }
}
