package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.SurfaceHostLimits
import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.ValidationMode
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.skia.Bitmap

/** An `Image` in the 24 dp icon box, so a 64x64 scene holds several. */
@Composable
internal fun IconImage(url: String, description: String) =
    Image(url = url, description = description, variant = ImageVariant.Icon)

/** A PNG of [width]x[height]: red left quarter, green middle half, blue right quarter. */
private fun stripedPng(width: Int, height: Int): ByteArray {
    val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    for (x in 0 until width) for (y in 0 until height) {
        val rgb =
            when {
                x < width / 4 -> 0xFF0000
                x < width * 3 / 4 -> 0x00FF00
                else -> 0x0000FF
            }
        image.setRGB(x, y, rgb)
    }
    return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
}

/**
 * The box each `ImageVariant` gives an `Image`. Each test loads URLs no other test does.
 */
@OptIn(AnysduiInternalApi::class)
class ImageVariantRenderTest {

    private val allowed = ImageSourcePolicy(setOf("https://img.example.com"))

    private class Frame(val pixels: IntArray, val width: Int, val bounds: Map<String, Rect>) {
        fun at(x: Int, y: Int) = pixels[y * width + x]
    }

    /**
     * Draws [content] in a [width]x[height] scene with every image fetch answered by [pngs] (keyed
     * by URL) until each of [descriptions] is drawn as a picture; returns the frame.
     */
    private fun render(
        width: Int,
        height: Int,
        pngs: Map<String, ByteArray>,
        descriptions: Set<String>,
        policy: ImageSourcePolicy = allowed,
        content: @Composable () -> Unit,
    ): Frame {
        val client = HttpClient(MockEngine { respond(pngs.getValue(it.url.toString())) })
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        try {
            val loader = ImageLoader<ImageKey>(MAX_IMAGE_FETCHES, MAX_HELD_IMAGE_BYTES, scope)
            return runBlocking(dispatcher) {
                val scene =
                    ImageComposeScene(width, height, Density(1f), dispatcher) {
                        CompositionLocalProvider(
                            LocalImageHttpClient provides client,
                            LocalImageSourcePolicy provides policy,
                            LocalImageLoader provides loader,
                        ) {
                            MaterialTheme { content() }
                        }
                    }
                try {
                    withTimeout(30_000) {
                        while (true) {
                            val bitmap = Bitmap.makeFromImage(scene.render())
                            val bounds =
                                scene.semanticsOwners
                                    .flatMap { it.getAllSemanticsNodes(mergingEnabled = false) }
                                    .mapNotNull { node ->
                                        node.config
                                            .getOrNull(SemanticsProperties.ContentDescription)
                                            ?.singleOrNull()
                                            ?.let { it to node.boundsInRoot }
                                    }
                                    .toMap()
                            if (bounds.keys.containsAll(descriptions)) {
                                val pixels =
                                    IntArray(width * height) {
                                        bitmap.getColor(it % width, it / width)
                                    }
                                return@withTimeout Frame(pixels, width, bounds)
                            }
                            delay(20)
                        }
                        @Suppress("UNREACHABLE_CODE") error("unreachable")
                    }
                } finally {
                    scene.close()
                }
            }
        } finally {
            dispatcher.close()
            scope.cancel()
            client.close()
        }
    }

    @Test
    fun twoPicturesOfDifferentSizesWithTheSameVariantGetTheSameBox() {
        val small = "https://img.example.com/variant-small.png"
        val large = "https://img.example.com/variant-large.png"
        val frame =
            render(
                200,
                300,
                mapOf(small to solidPng(0x00FF00, size = 8), large to solidPng(0x00FF00, 300)),
                setOf("small", "large"),
            ) {
                Column {
                    Image(url = small, description = "small", variant = ImageVariant.SmallFeature)
                    Image(url = large, description = "large", variant = ImageVariant.SmallFeature)
                }
            }
        val first = frame.bounds.getValue("small")
        val second = frame.bounds.getValue("large")
        assertEquals(96f, first.width, "smallFeature is 96 dp wide")
        assertEquals(96f, first.height, "smallFeature is 96 dp high")
        assertEquals(first.size, second.size)
    }

    @Test
    fun eachVariantDrawsItsDocumentedBox() {
        val expected =
            mapOf(
                ImageVariant.Icon to (24f to 24f),
                ImageVariant.Avatar to (40f to 40f),
                ImageVariant.SmallFeature to (96f to 96f),
                ImageVariant.MediumFeature to (200f to 160f),
                ImageVariant.LargeFeature to (200f to 240f),
                ImageVariant.Header to (200f to 200f),
            )
        for ((variant, size) in expected) {
            val url = "https://img.example.com/variant-box-${variant.name}.png"
            val frame =
                render(200, 300, mapOf(url to solidPng(0x00FF00)), setOf("pic")) {
                    Image(url = url, description = "pic", variant = variant)
                }
            val box = frame.bounds.getValue("pic")
            assertEquals(size, box.width to box.height, variant.name)
        }
    }

    /** A 32x16 striped picture in the 96 dp smallFeature box. */
    private fun striped(fit: ImageFit): Frame {
        val url = "https://img.example.com/variant-fit-${fit.name}.png"
        return render(96, 96, mapOf(url to stripedPng(32, 16)), setOf("pic")) {
            Image(url = url, description = "pic", fit = fit, variant = ImageVariant.SmallFeature)
        }
    }

    private fun Int.isRed() = (this shr 16 and 0xFF) > 200 && (this shr 8 and 0xFF) < 50

    private fun Int.isGreen() = (this shr 8 and 0xFF) > 200 && (this shr 16 and 0xFF) < 50

    private fun Int.isBlue() = (this and 0xFF) > 200 && (this shr 8 and 0xFF) < 50

    @Test
    fun containShowsTheWholePictureInsideTheBox() {
        val frame = striped(ImageFit.Contain)
        // Scaled by 3 to 96x48, centred: both outer stripes show, the bands above and below are
        // empty.
        assertTrue(frame.at(2, 48).isRed(), "the left stripe shows")
        assertTrue(frame.at(48, 48).isGreen())
        assertTrue(frame.at(93, 48).isBlue(), "the right stripe shows")
        assertTrue(!frame.at(48, 10).isGreen() && !frame.at(48, 85).isGreen(), "letterboxed")
    }

    @Test
    fun coverFillsTheBoxAndCropsThePicture() {
        val frame = striped(ImageFit.Cover)
        // Scaled by 6 to 192x96 and centred: only the middle half, the green stripe, shows.
        for (y in listOf(2, 48, 93)) for (x in listOf(2, 48, 93)) {
            assertTrue(frame.at(x, y).isGreen(), "($x, $y) is cropped to the green stripe")
        }
    }

    private fun node(id: String, component: String, vararg props: Pair<String, JsonElement>) =
        buildJsonObject {
            put("id", JsonPrimitive(id))
            put("component", JsonPrimitive(component))
            props.forEach { (key, value) -> put(key, value) }
        }

    private fun children(vararg ids: String) =
        "children" to buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } }

    private fun image(id: String, url: String, vararg props: Pair<String, JsonElement>) =
        node(id, "Image", "url" to JsonPrimitive(url), "description" to JsonPrimitive(id), *props)

    /** Draws a surface of [components] through the basic renderer, as [render] does. */
    private fun renderSurface(
        width: Int,
        height: Int,
        pngs: Map<String, ByteArray>,
        vararg components: JsonObject,
    ): Frame {
        val surfaces =
            SurfaceHost(validationMode = ValidationMode.LENIENT, limits = SurfaceHostLimits())
        surfaces.apply(CreateSurface("s", components = components.toList()))
        assertEquals(emptyList(), surfaces.emittedErrors.toList())
        val ids = components.filter { it["component"] == JsonPrimitive("Image") }
        return render(
            width,
            height,
            pngs,
            ids.map { it.getValue("id").jsonPrimitive.content }.toSet(),
        ) {
            SduiSurface(host = surfaces, surfaceId = "s", renderer = ComposeFoundationRenderer)
        }
    }

    /** A node's own weight wins over the variant box: in a row it takes the row's width. */
    @Test
    fun aNodesWeightOverridesTheVariantBox() {
        val url = "https://img.example.com/variant-weight.png"
        val frame =
            renderSurface(
                200,
                100,
                mapOf(url to solidPng(0x00FF00)),
                node("root", "Row", children("pic")),
                image("pic", url, "variant" to JsonPrimitive("icon"), "weight" to JsonPrimitive(1)),
            )
        val box = frame.bounds.getValue("pic")
        assertEquals(200f, box.width, "the weight fills the row")
        assertEquals(24f, box.height, "the icon box still sets the height")
    }

    /**
     * A horizontal List gives its items unbounded width: a full-width variant then takes 320 dp,
     * not its bitmap's width.
     */
    @Test
    fun fullWidthVariantsInAHorizontalListGetTheFallbackWidth() {
        val small = "https://img.example.com/variant-list-small.png"
        val large = "https://img.example.com/variant-list-large.png"
        val frame =
            renderSurface(
                800,
                300,
                mapOf(small to solidPng(0x00FF00, size = 8), large to solidPng(0x00FF00, 500)),
                node(
                    "root",
                    "List",
                    children("a", "b"),
                    "direction" to JsonPrimitive("horizontal"),
                ),
                image("a", small),
                image("b", large),
            )
        for (id in listOf("a", "b")) {
            val box = frame.bounds.getValue(id)
            assertEquals(320f to 160f, box.width to box.height, id)
        }
    }

    /** A refused image's placeholder takes the variant's box, bounded or not. */
    @Test
    fun thePlaceholderTakesTheVariantBox() {
        val sizes = mutableMapOf<String, IntSize>()
        render(800, 300, emptyMap(), emptySet(), policy = ImageSourcePolicy()) {
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                for (variant in listOf(ImageVariant.SmallFeature, ImageVariant.MediumFeature)) {
                    Box(Modifier.onSizeChanged { sizes[variant.name] = it }) {
                        Image(url = "https://img.example.com/refused.png", variant = variant)
                    }
                }
            }
        }
        assertEquals(IntSize(96, 96), sizes[ImageVariant.SmallFeature.name])
        assertEquals(IntSize(320, 160), sizes[ImageVariant.MediumFeature.name])
    }

    /**
     * Compact variants (`Avatar` 40 dp, `Icon` 24 dp) render a compact placeholder without
     * multi-line padded text while keeping their documented box size and accessible description.
     */
    @Test
    fun compactVariantsUseCompactPlaceholderWithAccessibleDescription() {
        val sizes = mutableMapOf<String, IntSize>()
        val frame =
            render(
                200,
                200,
                emptyMap(),
                setOf("Jane avatar", "Badge icon"),
                policy = ImageSourcePolicy(),
            ) {
                Column {
                    Box(Modifier.onSizeChanged { sizes[ImageVariant.Avatar.name] = it }) {
                        Image(
                            url = "https://img.example.com/avatar.png",
                            description = "Jane avatar",
                            variant = ImageVariant.Avatar,
                        )
                    }
                    Box(Modifier.onSizeChanged { sizes[ImageVariant.Icon.name] = it }) {
                        Image(
                            url = "https://img.example.com/icon.png",
                            description = "Badge icon",
                            variant = ImageVariant.Icon,
                        )
                    }
                }
            }
        assertEquals(IntSize(40, 40), sizes[ImageVariant.Avatar.name])
        assertEquals(IntSize(24, 24), sizes[ImageVariant.Icon.name])
        assertEquals(40f to 40f, frame.bounds.getValue("Jane avatar").let { it.width to it.height })
        assertEquals(24f to 24f, frame.bounds.getValue("Badge icon").let { it.width to it.height })
    }
}
