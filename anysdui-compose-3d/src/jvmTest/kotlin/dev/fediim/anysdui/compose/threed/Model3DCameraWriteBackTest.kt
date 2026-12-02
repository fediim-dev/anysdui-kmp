package dev.fediim.anysdui.compose.threed

import androidx.compose.runtime.Applier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.DataModel
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SduiTransport
import dev.fediim.anysdui.runtime.SurfaceState
import dev.fediim.anysdui.validation.ComponentNode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * #549: the camera a gesture ends on is written where `Model3D` reads it. A JVM gesture needs a
 * live renderer, so these tests call the gesture-end handler ([writeCameraBack]) directly with the
 * scope the real template machinery gives each row.
 */
class Model3DCameraWriteBackTest {

    private class UnitApplier : Applier<Unit> {
        override val current: Unit = Unit

        override fun down(node: Unit) {}

        override fun up() {}

        override fun insertTopDown(index: Int, instance: Unit) {}

        override fun insertBottomUp(index: Int, instance: Unit) {}

        override fun remove(index: Int, count: Int) {}

        override fun move(from: Int, to: Int, count: Int) {}

        override fun clear() {}

        override fun onEndChanges() {}
    }

    private class Recording : SduiTransport {
        val sent = mutableListOf<A2uiMessage>()

        override fun send(message: A2uiMessage) {
            sent += message
        }

        override val incoming: Flow<A2uiMessage> = emptyFlow()
    }

    /**
     * `Rows` renders its `children` (a template over a list); a `Model3D` node keeps the scope it
     * is composed in.
     */
    private class ScopeCapture : CatalogRenderer {
        val scopes = mutableMapOf<String?, RenderScope>()
        override val catalogId: String = CATALOG_ID
        override val supportedComponentNames: Set<String> = setOf("Rows", "Model3D")

        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
            if (node.component == "Rows") {
                scope.RenderChildren(node, "children")
            } else {
                // As Model3D does: the scope comes from the composition local, not from the
                // argument.
                val local = LocalRenderScope.current
                if (local != null) scopes[local.pathPrefix] = local
            }
        }
    }

    private class Hosted(
        val state: SurfaceState,
        val transport: Recording,
        val scopes: Map<String?, RenderScope>,
    ) {
        fun sent(): List<Pair<String?, JsonElement?>> =
            transport.sent.map { it as UpdateDataModel }.map { it.path to it.value }
    }

    private fun binding(path: String) = buildJsonObject { put("@path", path) }

    private fun model(vararg bindings: Pair<String, String>) = buildJsonObject {
        put("id", "model")
        put("component", "Model3D")
        put("src", "https://example.com/model.glb")
        bindings.forEach { (prop, path) -> put(prop, binding(path)) }
    }

    private val twoItems = buildJsonObject {
        put(
            "items",
            buildJsonArray { repeat(2) { add(buildJsonObject { put("name", "item$it") }) } },
        )
    }

    /** A surface whose root is the model itself. */
    private fun atSurface(model: JsonObject, data: JsonObject, block: Hosted.() -> Unit) =
        hosted(listOf(JsonObject(model + ("id" to JsonPrimitive("root")))), data, block)

    /** A surface whose root renders the model once per item of `/items`. */
    private fun inRows(model: JsonObject, data: JsonObject = twoItems, block: Hosted.() -> Unit) =
        hosted(
            listOf(
                buildJsonObject {
                    put("id", "root")
                    put("component", "Rows")
                    putJsonObject("children") {
                        put("componentId", "model")
                        put("path", "/items")
                    }
                },
                model,
            ),
            data,
            block,
        )

    private fun hosted(components: List<JsonObject>, data: JsonObject, block: Hosted.() -> Unit) =
        runBlocking {
            val clock = BroadcastFrameClock()
            val recomposer = Recomposer(coroutineContext + clock)
            val runner = launch(clock) { recomposer.runRecomposeAndApplyChanges() }
            val transport = Recording()
            val state = SurfaceState(SURFACE_ID, CATALOG_ID, transport = transport)
            state.apply(
                CreateSurface(SURFACE_ID, CATALOG_ID, components = components, dataModel = data)
            )
            val renderer = ScopeCapture()
            val composition = Composition(UnitApplier(), recomposer)
            composition.setContent { SduiSurface(state, renderer) }
            Snapshot.sendApplyNotifications()
            yield()
            try {
                Hosted(state, transport, renderer.scopes).block()
            } finally {
                composition.dispose()
                recomposer.close()
                runner.cancel()
            }
        }

    private fun number(value: Float) = JsonPrimitive(value)

    @Test
    fun aGestureOnTheSecondRowWritesUnderThatRowsItem() =
        inRows(
            model(
                "cameraDistance" to "camera/distance",
                "cameraAzimuth" to "camera/azimuth",
                "cameraElevation" to "camera/elevation",
            )
        ) {
            assertEquals(setOf<String?>("/items/0", "/items/1"), scopes.keys)
            val firstRow = state.dataModel["/items/0"]

            writeCameraBack(scopes.getValue("/items/1"), "model", 6f, 40f, 20f)

            assertEquals(number(6f), state.dataModel["/items/1/camera/distance"])
            assertEquals(number(40f), state.dataModel["/items/1/camera/azimuth"])
            assertEquals(number(20f), state.dataModel["/items/1/camera/elevation"])
            assertEquals(firstRow, state.dataModel["/items/0"], "the first row is untouched")
            assertNull(state.dataModel["/camera"], "nothing is written at the surface")
            assertEquals(
                listOf(
                    "/items/1/camera/distance" to number(6f),
                    "/items/1/camera/azimuth" to number(40f),
                    "/items/1/camera/elevation" to number(20f),
                ),
                sent(),
            )
        }

    /**
     * A camera property that is not bound uses the absolute fallback path, which names the root
     * even inside a row.
     */
    @Test
    fun anUnboundCameraInARowWritesTheRootCameraPaths() =
        inRows(model()) {
            writeCameraBack(scopes.getValue("/items/0"), "model", 6f, 40f, 20f)

            assertEquals(number(6f), state.dataModel["/camera/distance"])
            assertEquals(number(40f), state.dataModel["/camera/azimuth"])
            assertEquals(number(20f), state.dataModel["/camera/elevation"])
            assertNull(state.dataModel["/items/0/camera"], "nothing is written under the item")
            assertNull(state.dataModel["/items/1/camera"])
            assertEquals(
                listOf("/camera/distance", "/camera/azimuth", "/camera/elevation"),
                sent().map { it.first },
            )
        }

    @Test
    fun aRootOrIndexCameraBindingStoresAndSendsNothing() {
        for (path in listOf("", "/", "@index")) {
            val model =
                model(
                    "cameraDistance" to path,
                    "cameraAzimuth" to "orbit/x",
                    "cameraElevation" to "orbit/y",
                )
            atSurface(model, buildJsonObject { put("kept", true) }) {
                writeCameraBack(scopes.getValue(null), "root", 6f, 40f, 20f)
                assertEquals(
                    buildJsonObject {
                        put("kept", true)
                        putJsonObject("orbit") {
                            put("x", 40f)
                            put("y", 20f)
                        }
                    },
                    state.dataModel.root,
                    "path='$path'",
                )
                assertEquals(
                    listOf("/orbit/x", "/orbit/y"),
                    sent().map { it.first },
                    "path='$path'",
                )
            }
            inRows(model) {
                val before = state.dataModel["/items/1"]
                writeCameraBack(scopes.getValue("/items/0"), "model", 6f, 40f, 20f)
                assertEquals(
                    buildJsonObject {
                        put("name", "item0")
                        putJsonObject("orbit") {
                            put("x", 40f)
                            put("y", 20f)
                        }
                    },
                    state.dataModel["/items/0"],
                    "path='$path'",
                )
                assertEquals(before, state.dataModel["/items/1"], "path='$path'")
                assertEquals(
                    listOf("/items/0/orbit/x", "/items/0/orbit/y"),
                    sent().map { it.first },
                    "path='$path'",
                )
            }
        }
    }

    // #606: the path on the wire names where the value was stored, as a canonical pointer.
    @Test
    fun aBoundPathIsSentAsACanonicalPointer() {
        atSurface(
            model(
                "cameraDistance" to "orbit/x",
                "cameraAzimuth" to "orbit/y/",
                "cameraElevation" to "/a/",
            ),
            JsonObject(emptyMap()),
        ) {
            writeCameraBack(scopes.getValue(null), "root", 5f, 90f, 10f)
            assertEquals(listOf("/orbit/x", "/orbit/y", "/a"), sent().map { it.first })
            assertEquals(number(10f), state.dataModel["/a"])
        }
        inRows(
            model(
                "cameraDistance" to "/global/zoom/",
                "cameraAzimuth" to "x/",
                "cameraElevation" to "y",
            )
        ) {
            writeCameraBack(scopes.getValue("/items/1"), "model", 5f, 90f, 10f)
            assertEquals(
                listOf("/global/zoom", "/items/1/x", "/items/1/y"),
                sent().map { it.first },
            )
        }
        val expected =
            mapOf(
                "orbit/x" to "/orbit/x",
                "/a/" to "/a",
                "/a" to "/a",
                "a/" to "/a",
                "a~1b/" to "/a~1b",
                // These end in an empty key; dropping a slash would name another place.
                "//" to "//",
                "/a//" to "/a//",
            )
        for ((path, pointer) in expected) {
            assertEquals(pointer, canonicalPointer(path), "path='$path'")
            assertEquals(
                DataModel.decodePointer(path),
                DataModel.decodePointer(pointer),
                "path='$path' decodes elsewhere",
            )
        }
    }

    @Test
    fun fallbackAndBoundPathsAtSurfaceScope() {
        atSurface(model(), JsonObject(emptyMap())) {
            writeCameraBack(scopes.getValue(null), "root", 6.2f, 42f, 25f)
            assertEquals(number(6.2f), state.dataModel["/camera/distance"])
            assertEquals(number(42f), state.dataModel["/camera/azimuth"])
            assertEquals(number(25f), state.dataModel["/camera/elevation"])
            assertEquals(
                listOf(
                    "/camera/distance" to number(6.2f),
                    "/camera/azimuth" to number(42f),
                    "/camera/elevation" to number(25f),
                ),
                sent(),
            )
        }
        val bound =
            model(
                "cameraDistance" to "/viewport/zoom",
                "cameraAzimuth" to "/viewport/orbit/x",
                "cameraElevation" to "/viewport/orbit/y",
            )
        atSurface(bound, JsonObject(emptyMap())) {
            writeCameraBack(scopes.getValue(null), "root", 5f, 90f, 10f)
            assertEquals(number(5f), state.dataModel["/viewport/zoom"])
            assertEquals(number(90f), state.dataModel["/viewport/orbit/x"])
            assertEquals(number(10f), state.dataModel["/viewport/orbit/y"])
            assertEquals(
                listOf("/viewport/zoom", "/viewport/orbit/x", "/viewport/orbit/y"),
                sent().map { it.first },
            )
        }
        // A path that is not a string is no binding, for the write as for the read.
        val numberPath =
            JsonObject(model() + ("cameraDistance" to buildJsonObject { put("@path", 5) }))
        atSurface(numberPath, JsonObject(emptyMap())) {
            writeCameraBack(scopes.getValue(null), "root", 5f, 90f, 10f)
            assertEquals(number(5f), state.dataModel["/camera/distance"])
            assertNull(state.dataModel["/5"])
        }
        inRows(
            model(
                "cameraDistance" to "/global/zoom",
                "cameraAzimuth" to "x",
                "cameraElevation" to "y",
            )
        ) {
            writeCameraBack(scopes.getValue("/items/1"), "model", 5f, 90f, 10f)
            assertEquals(number(5f), state.dataModel["/global/zoom"])
            assertEquals(
                listOf("/global/zoom", "/items/1/x", "/items/1/y"),
                sent().map { it.first },
            )
        }
    }

    private companion object {
        const val SURFACE_ID = "s"
        const val CATALOG_ID = "urn:test:model3d-write-back"
    }
}
