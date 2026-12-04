# Tutorial: a design-system chatbot

You will build a chat in which a model answers with text and with your company's own design-system components. The model writes A2UI for your catalog; the agent checks it with `anysdui-agent` and sends it over a WebSocket; a Compose chat app draws the text bubbles and, inline, native components such as a product card. A tap on a component goes back to the agent as the next user turn.

The company in the tutorial is "Acme". Acme's design system holds eight chat components and ships either as a binary Android library (AAR) or as Kotlin Multiplatform source; the tutorial follows both. Everything you read below is copied from the compiling sample, [`samples/brand-chatbot`](https://github.com/fediim-dev/anysdui-kmp/tree/main/samples/brand-chatbot), and a test checks that every code block still matches its source file.

The sample needs no API key: a scripted model answers by default, so every step runs offline.

## 1. Prerequisites

- JDK 21 (`java -version`).
- The Android SDK. The sample is a standalone Gradle build, started from the repository root with `-p`, and a `-p` build does not read the repository's `local.properties`. Export the SDK path first, for example `export ANDROID_HOME=$HOME/Library/Android/sdk`, or put `sdk.dir=<path>` into a git-ignored `samples/brand-chatbot/local.properties`.
- The repository checked out: the sample builds the AnySDUI modules from the working tree.

The sample's `gradle.properties` holds the one switch you will use, the design-system variant:

<!-- source: gradle.properties -->
```properties
org.gradle.jvmargs=-Xmx8192M -XX:MaxMetaspaceSize=2048M -Dfile.encoding=UTF-8
kotlin.daemon.jvmargs=-Xmx4096M
android.useAndroidX=true
android.nonTransitiveRClass=true
ksp.useKSP2=true
# Which design-system variant the chat app and the synced catalog use: android or kmp.
acme.variant=android
```

Check: `./gradlew -p samples/brand-chatbot :chat-wire:compileKotlin` ends with `BUILD SUCCESSFUL`.

## 2. Choose the chat subset

A chat does not need your whole design system. Pick the few components a conversation needs and expose only those; a smaller catalog is a shorter prompt and fewer ways for a model to go wrong. Acme exposes eight:

| Component | What a model uses it for |
| --- | --- |
| `AcmeText` | A reply, a caption, a label |
| `AcmeIcon` | A brand icon (check, cart, truck) |
| `AcmeCard` | Grouping related content |
| `AcmeButton` | A tappable action |
| `AcmeQuickReplies` | A row of suggested replies |
| `AcmeProductCard` | One product with its Buy button |
| `AcmeOrderStatus` | The state of an order |
| `AcmeTextField` | Free text, such as a delivery note |

`acme-designsystem` stands in for Acme's binary design system. It knows nothing about AnySDUI. This is its order state and its product card:

<!-- source: acme-designsystem/src/main/kotlin/com/acme/ds/AcmeComponents.kt -->
```kotlin
enum class AcmeOrderState {
    Placed,
    Packed,
    Shipped,
}
```

<!-- source: acme-designsystem/src/main/kotlin/com/acme/ds/AcmeComponents.kt -->
```kotlin
@Composable
fun AcmeProductCard(
    title: String,
    price: String,
    buyLabel: String,
    onBuy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAcmeColors.current
    AcmeCard(modifier) {
        BasicText(
            title,
            style =
                TextStyle(color = colors.onSurface, fontSize = 20.sp, fontWeight = FontWeight.Bold),
        )
        BasicText(price, style = TextStyle(color = colors.muted, fontSize = 16.sp))
        AcmeButton(onClick = onBuy) {
            BasicText(buyLabel, style = TextStyle(color = colors.onPrimary, fontSize = 16.sp))
        }
    }
}
```

Check: `./gradlew -p samples/brand-chatbot :acme-designsystem:compileDebugKotlin`.

## 3. Wire the design-system module

AnySDUI reads annotations, so it needs a module whose source carries them. How you get one depends on how your company holds its design system. Both branches serve the same catalog id, `urn:acme:brand:1.0.0`, and the same component names, so the agent and the app work with either.

The sample is a standalone build. Its `settings.gradle.kts` takes the AnySDUI modules from the working tree; in your own project you depend on the published `dev.fediim` artifacts instead (see [Publishing](../guides/release/publishing.md)).

<!-- source: settings.gradle.kts -->
```kotlin
if (!useMaven) {
    // The AnySDUI modules come from the working tree unless -PanysduiUseMaven=true is passed.
    includeBuild("../..") {
        dependencySubstitution {
            listOf(
                    "anysdui-annotations",
                    "anysdui-processor",
                    "anysdui-runtime",
                    "anysdui-protocol",
                    "anysdui-validation",
                    "anysdui-agent",
                    "anysdui-compose-basic",
                    "anysdui-compose-testing",
                )
                .forEach { module ->
                    substitute(module("dev.fediim:$module")).using(project(":$module"))
                }
        }
    }
}
```

### Branch A: the design system is an Android-only AAR

A library module cannot take a local `.aar` file as a dependency, so the design system is a module here, and `acme-sdui-android` is a plain `com.android.library` that wraps it. KSP writes the catalog to `build/generated/ksp/debug/resources/catalog.json`.

<!-- source: acme-sdui-android/build.gradle.kts -->
```kotlin
plugins {
    alias(libs.plugins.androidLibrary)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.ksp)
}

// Variant "android": the design system is an AAR with no Kotlin Multiplatform, so this module wraps
// each of its components in a thin annotated function. KSP writes the catalog to
// build/generated/ksp/debug/resources/catalog.json.
android {
    namespace = "com.acme.sdui"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    defaultConfig { minSdk = libs.versions.android.minSdk.get().toInt() }
}

ksp {
    arg("anysdui.catalogId", "urn:acme:brand")
    arg("anysdui.libraryVersion", "1.0.0")
    // The catalog `instructions`. The text is the option, so editing the file reruns KSP.
    arg(
        "anysdui.instructions",
        providers
            .fileContents(layout.projectDirectory.file("catalog-instructions.md"))
            .asText
            .get(),
    )
}

dependencies {
    implementation(project(":acme-designsystem"))
    implementation("dev.fediim:anysdui-annotations:1.0.0-alpha04")
    api("dev.fediim:anysdui-runtime:1.0.0-alpha04")
    implementation(libs.compose.foundation)
    ksp("dev.fediim:anysdui-processor:1.0.0-alpha04")
}
```

Check: `./gradlew -p samples/brand-chatbot :acme-sdui-android:compileDebugKotlin`.

### Branch B: the design system is Kotlin Multiplatform source

The components are annotated directly in `commonMain`, and KSP runs on the common metadata. The module has JVM and Android targets only. The catalog is written to `build/generated/ksp/metadata/commonMain/resources/catalog.json`.

<!-- source: acme-sdui-kmp/build.gradle.kts -->
```kotlin
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.ksp)
}

// Variant "kmp": the design system is Kotlin Multiplatform source, so its components carry the
// annotations directly. KSP writes the catalog to
// build/generated/ksp/metadata/commonMain/resources/catalog.json.
kotlin {
    jvmToolchain(21)
    jvm()

    android {
        namespace = "com.acme.sdui.kmp"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
    }

    sourceSets {
        commonMain {
            kotlin.srcDir(layout.buildDirectory.dir("generated/ksp/metadata/commonMain/kotlin"))
            dependencies {
                implementation("dev.fediim:anysdui-annotations:1.0.0-alpha04")
                api("dev.fediim:anysdui-runtime:1.0.0-alpha04")
                implementation(libs.compose.runtime)
                implementation(libs.compose.foundation)
                implementation(libs.compose.ui)
            }
        }
    }
}

ksp {
    arg("anysdui.catalogId", "urn:acme:brand")
    arg("anysdui.libraryVersion", "1.0.0")
    // One instructions file for both variants, so they cannot diverge.
    arg(
        "anysdui.instructions",
        providers
            .fileContents(
                layout.projectDirectory.file("../acme-sdui-android/catalog-instructions.md")
            )
            .asText
            .get(),
    )
}

dependencies {
    add("kspCommonMainMetadata", "dev.fediim:anysdui-processor:1.0.0-alpha04")
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask<*>>().configureEach {
    if (name != "kspCommonMainKotlinMetadata") {
        dependsOn("kspCommonMainKotlinMetadata")
    }
}
```

Check: `./gradlew -p samples/brand-chatbot :acme-sdui-kmp:compileKotlinJvm`.

## 4. Annotate: usage and examples are the prompt

What you write in `@SduiUsage` and `@SduiExample` is what the model reads. `@SduiUsage` says when to pick a component and when not to; `@SduiExample` is a complete, valid surface the model copies from. Write them as you would brief a new colleague.

In branch A each wrapper is a thin function over the design system's component, served under the design system's own name:

<!-- source: acme-sdui-android/src/main/kotlin/com/acme/sdui/components/AcmeWrappers.kt -->
```kotlin
@SduiExample(
    name = "acme-product-card",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "product"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "product", "components": [
    {"id": "root", "component": "AcmeProductCard", "title": "Trail Runner", "price": "89 EUR", "buyLabel": "Buy", "onBuy": {"event": {"name": "buy", "context": {"sku": "trail-runner"}}}}
  ]}}
]""",
)
@SduiUsage(
    "One product the user asked about, with its Buy button. onBuy must be the event buy with the product's sku in its context."
)
@SduiComponent(name = "AcmeProductCard")
@Composable
fun AcmeProductCardSdui(
    title: String,
    price: String,
    buyLabel: String,
    @SduiUserGesture onBuy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AcmeProductCard(
        title = title,
        price = price,
        buyLabel = buyLabel,
        onBuy = onBuy,
        modifier = modifier,
    )
}
```

In branch B the design-system function carries the same annotations itself:

<!-- source: acme-sdui-kmp/src/commonMain/kotlin/com/acme/sdui/components/AcmeComponents.kt -->
```kotlin
@SduiExample(
    name = "acme-product-card",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "product"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "product", "components": [
    {"id": "root", "component": "AcmeProductCard", "title": "Trail Runner", "price": "89 EUR", "buyLabel": "Buy", "onBuy": {"event": {"name": "buy", "context": {"sku": "trail-runner"}}}}
  ]}}
]""",
)
@SduiUsage(
    "One product the user asked about, with its Buy button. onBuy must be the event buy with the product's sku in its context."
)
@SduiComponent
@Composable
fun AcmeProductCard(
    title: String,
    price: String,
    buyLabel: String,
    @SduiUserGesture onBuy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAcmeColors.current
    AcmeCard(modifier) {
        BasicText(
            title,
            style =
                TextStyle(color = colors.onSurface, fontSize = 20.sp, fontWeight = FontWeight.Bold),
        )
        BasicText(price, style = TextStyle(color = colors.muted, fontSize = 16.sp))
        AcmeButton(onClick = onBuy) {
            BasicText(buyLabel, style = TextStyle(color = colors.onPrimary, fontSize = 16.sp))
        }
    }
}
```

Check: compile as in step 3, then open the generated `catalog.json` and look for `x-usage` and `x-example` on `AcmeProductCard`.

## 5. Brand theme

The brand colours live in the design system, and every Acme component reads them from `LocalAcmeColors`. To put them into the catalog, mark an object with `@SduiTheme`: each property becomes a colour token the catalog declares.

<!-- source: acme-sdui-android/src/main/kotlin/com/acme/sdui/BrandColors.kt -->
```kotlin
package com.acme.sdui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import com.acme.ds.AcmeIcons
import com.acme.ds.LocalAcmeColors
import com.acme.ds.LocalAcmeTypography
import dev.fediim.anysdui.annotations.ResType
import dev.fediim.anysdui.annotations.SduiTheme

/**
 * The catalog's declared brand colour tokens. A model may set any of them on `AcmeText.color` or
 * `AcmeIcon.tint`; the validators read the names from the catalog's types file (the app) or its
 * bundle (the agent).
 */
@SduiTheme(ResType.COLOR)
object BrandColors {
    val primary: Color
        @Composable get() = LocalAcmeColors.current.primary

    val onPrimary: Color
        @Composable get() = LocalAcmeColors.current.onPrimary

    val surface: Color
        @Composable get() = LocalAcmeColors.current.surface

    val onSurface: Color
        @Composable get() = LocalAcmeColors.current.onSurface

    val muted: Color
        @Composable get() = LocalAcmeColors.current.muted
}

/** The catalog's declared brand typography tokens (`title`, `body`, `caption`). */
@SduiTheme(ResType.TYPOGRAPHY)
object BrandTypography {
    val title: TextStyle
        @Composable get() = LocalAcmeTypography.current.title

    val body: TextStyle
        @Composable get() = LocalAcmeTypography.current.body

    val caption: TextStyle
        @Composable get() = LocalAcmeTypography.current.caption
}

/** The catalog's declared brand icon tokens (`check`, `cart`, `truck`). */
@SduiTheme(ResType.ICON)
object BrandIcons {
    val Check: ImageVector = AcmeIcons.Check
    val Cart: ImageVector = AcmeIcons.Cart
    val Truck: ImageVector = AcmeIcons.Truck
}
```

The object may have any name: the generated renderer imports it. The app wraps its conversation in one theme entry point, `com.acme.sdui.AcmeTheme`, which both variants provide; the app never names `com.acme.ds` itself.

<!-- source: acme-sdui-android/src/main/kotlin/com/acme/sdui/AcmeTheme.kt -->
```kotlin
package com.acme.sdui

import androidx.compose.runtime.Composable

/** The one theme entry point of this module; the chat app wraps its conversation in it. */
@Composable
fun AcmeTheme(content: @Composable () -> Unit) {
    com.acme.ds.AcmeTheme(content = content)
}
```

One limit to know: the sample applies the theme through the design system's own `CompositionLocal`; it does not use `anysdui-theme-import`, because a `ThemeSpec` reaches only token-typed parameters and Acme has no design-token export (see [Importing design tokens](../guides/catalog/design-tokens.md#importing-design-tokens-dtcg-agenui) if you do). The brand colour tokens reach both validators through the build: KSP writes their names to `anysdui_types.brand.json` and inlines them into `catalog.bundle.json`. The app passes the types file to `CatalogValidator.fromJsonString(catalogJson, typesJson)`, and the agent loads the bundle. So `{"type":"color","value":"muted"}` is accepted on `AcmeText.color`, while a token the catalog does not declare is refused (`Unknown color token`). `AcmeText` keeps `Color.Unspecified` as its default, so the button still colours its label.

Check: `./gradlew -p samples/brand-chatbot :acme-sdui-android:compileDebugKotlin`.

## 6. Catalog instructions

`catalog-instructions.md` carries the brand voice and the usage rules that no single component can say. KSP copies its text into the catalog's `instructions`, and the agent puts it into the prompt. Both variants read this one file, so they cannot diverge.

<!-- source: acme-sdui-android/catalog-instructions.md -->
```text
You are the Acme shop assistant: friendly, short, no jargon. Write one or two sentences of text, then the UI. Every message creates one new surface with a new surfaceId (m1, m2, m3, in order); never reuse a surfaceId. Exactly one component has the id root; other ids are snake_case names. A container lists its children as an array of ids in content. Use AcmeProductCard only for a product the user asked about, and take its title and price only from the user's question or from data you were given; never invent a price or a sku. A Buy action is the event buy with the product's sku in its context: {"onBuy": {"event": {"name": "buy", "context": {"sku": "trail-runner"}}}}. After a buy, answer with an AcmeOrderStatus, an AcmeText summary interpolated with formatString, and an AcmeTextField for a delivery note with a required check. Offer next steps as AcmeQuickReplies holding AcmeButtons whose onClick is the event reply with the button text in its context. Set a colour only on AcmeText.color or AcmeIcon.tint, and only to one of the five brand tokens (primary, onPrimary, surface, onSurface, muted) as {"type": "color", "value": "muted"}; set AcmeText.style to a typography token (title, body, caption) as {"type": "typography", "value": "caption"}; set AcmeIcon.icon to an icon token (check, cart, truck) as {"type": "icon", "value": "cart"}. You may mix a basic-catalog Divider inside an AcmeCard by setting its @catalogId to "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json".
```

Check: `grep -c "Acme shop assistant" samples/brand-chatbot/acme-sdui-android/build/generated/ksp/debug/resources/catalog.json` prints `1`.

## 7. Build and copy the catalog

The agent and the app load the catalog at run time. A Gradle task copies the selected variant's `catalog.json`, `anysdui_types.brand.json` and `catalog.bundle.json` next to the code that needs them, so the copies cannot go stale: the agent reads the bundle from its classpath, the app reads the catalog and the types file from its assets.

<!-- source: build.gradle.kts -->
```kotlin
// The generated catalog files of the selected variant, as the agent and the chat app read them.
val acmeVariant = providers.gradleProperty("acme.variant").getOrElse("android")

val syncAcmeCatalog by
    tasks.registering(Sync::class) {
        val (kspTask, resourcesDir) =
            when (acmeVariant) {
                "kmp" ->
                    ":acme-sdui-kmp:kspCommonMainKotlinMetadata" to
                        "acme-sdui-kmp/build/generated/ksp/metadata/commonMain/resources"
                else ->
                    ":acme-sdui-android:kspDebugKotlin" to
                        "acme-sdui-android/build/generated/ksp/debug/resources"
            }
        dependsOn(kspTask)
        // The app reads catalog.json and the types file; the agent reads the bundle, which inlines
        // the brand tokens.
        from(layout.projectDirectory.dir(resourcesDir)) {
            include("catalog.json", "anysdui_types.brand.json", "catalog.bundle.json")
        }
        // The basic catalog is mixed in alongside the brand catalog (multi-catalog rendering).
        from(layout.projectDirectory.dir("../../contract/catalogs")) {
            include("compose-basic-catalog.json", "compose-basic-catalog.bundle.json")
        }
        into(layout.buildDirectory.dir("acme-catalog"))
    }
```

Check: `./gradlew -p samples/brand-chatbot syncAcmeCatalog`, then `grep -o "urn:acme:brand:1.0.0" samples/brand-chatbot/build/acme-catalog/catalog.json` and `ls samples/brand-chatbot/build/acme-catalog` lists the three files. Add `-Pacme.variant=kmp` to use the KMP variant.

## 8. The agent

`chat-agent` is a Ktor server on `anysdui-agent`. There is one `A2uiGenerator` per agent, built from the synced catalog bundle; one `ChatSession` per connection creates its `A2uiRequestProcessor` from the capabilities the app sends in its first frame.

The model sits behind a function type. The default is a scripted model, so the sample runs offline and the conversation is testable:

<!-- source: chat-agent/src/main/kotlin/com/acme/chat/agent/ScriptedModel.kt -->
```kotlin
fun scriptedModel(): ChatModel = { _, turns ->
    val last = turns.last().text
    val surfaceId = "m${turns.size}"
    when {
        last.startsWith("User tapped \"buy\"") -> orderReply(surfaceId, skuOf(last))
        last.contains("shoe", ignoreCase = true) -> productReply(surfaceId)
        else -> greetingReply(surfaceId)
    }
}
```

The session puts the brand text and the SDK's `promptSnippet` into the system prompt, turns a tapped action into a user turn, and gives a refused reply exactly one repair turn:

<!-- source: chat-agent/src/main/kotlin/com/acme/chat/agent/ChatSession.kt -->
```kotlin
class ChatSession(
    generator: A2uiGenerator,
    private val model: ChatModel,
    capabilitiesJson: String,
    private val limits: AgentLimits,
) {
    private val processor =
        generator.createProcessor(A2uiRendererCapabilities.fromJson(capabilitiesJson, limits))
    private val systemPrompt = BRAND_PREAMBLE + "\n\n" + processor.promptSnippet
    private val history = mutableListOf<ChatTurn>()

    suspend fun onUserText(text: String): List<ResponsePart> = answer(text)

    /**
     * Turns the tapped [action] (the A2UI `action` message as JSON) into the user turn `User tapped
     * "<name>" <context JSON>` and answers it.
     *
     * @throws IllegalArgumentException when [action] is not an A2UI action message.
     */
    suspend fun onAction(action: JsonObject): List<ResponsePart> {
        val tapped =
            A2uiJson.decodeFromJsonElement(A2uiMessageSerializer, action) as? Action
                ?: throw IllegalArgumentException("The frame is not an A2UI action message")
        return answer("User tapped \"${tapped.name}\" ${tapped.context}")
    }

    /**
     * Reads a streamed model answer chunk by chunk through [A2uiRequestProcessor.createStream].
     *
     * [Invariant] Emits text parts as chunks arrive and each A2UI message once it has closed and
     * been validated, so a block's messages may come over several parts.
     */
    fun parseStreamedReply(chunks: Iterable<String>): List<ResponsePart> {
        val stream = processor.createStream()
        return buildList {
            for (chunk in chunks) addAll(stream.accept(chunk))
            addAll(stream.finish())
        }
    }

    private suspend fun answer(userText: String): List<ResponsePart> {
        // Bounded input: long user text is cut, and only the newest turns go to the model.
        val asked =
            history.takeLast(MAX_HISTORY_TURNS) + ChatTurn(Role.User, userText.take(MAX_USER_CHARS))
        var recorded = model(systemPrompt, asked)
        val firstReply = recorded
        fun apologise(): List<ResponsePart> {
            recorded = APOLOGY
            return listOf(TextPart(APOLOGY))
        }
        val parts =
            try {
                processor.parseResponse(firstReply)
            } catch (refused: A2uiValidationException) {
                val hint =
                    refused.readable.toPromptText(limits).ifBlank {
                        refused.errors.toPromptText(limits)
                    }
                val repair =
                    asked + ChatTurn(Role.Assistant, firstReply) + ChatTurn(Role.User, hint)
                recorded = model(systemPrompt, repair)
                try {
                    processor.parseResponse(recorded)
                } catch (_: A2uiValidationException) {
                    apologise()
                } catch (_: A2uiParseException) {
                    apologise()
                }
            } catch (_: A2uiParseException) {
                apologise()
            }
        history += asked.last()
        history += ChatTurn(Role.Assistant, recorded)
        return parts
    }
}
```

The WebSocket route reads the first frame as `hello`, then answers every `user` or `action` frame with one `bot` frame:

<!-- source: chat-agent/src/main/kotlin/com/acme/chat/agent/Main.kt -->
```kotlin
fun Application.chatModule(model: ChatModel) {
    val limits = AgentLimits()
    val generator = loadBrandGenerator(limits)

    install(WebSockets) { maxFrameSize = 1024 * 1024L }
    routing {
        webSocket("/chat") {
            val hello = decodeClientFrame(incomingText())
            if (hello !is ClientFrame.Hello)
                return@webSocket refuse("The first frame must be hello")
            val session =
                try {
                    ChatSession(generator, model, hello.capabilities.toString(), limits)
                } catch (e: IllegalArgumentException) {
                    return@webSocket refuse("The hello capabilities were refused: ${e.message}")
                }
            for (frame in incoming) {
                val text = (frame as? Frame.Text)?.readText() ?: continue
                val reply =
                    try {
                        when (val received = decodeClientFrame(text)) {
                            is ClientFrame.User -> toBotFrame(session.onUserText(received.text))
                            is ClientFrame.ActionTaken ->
                                toBotFrame(session.onAction(received.action))
                            else -> ServerFrame.Error("Expected a user or action frame")
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        ServerFrame.Error("The answer failed: ${e::class.simpleName}")
                    }
                send(Frame.Text(encodeFrame(reply)))
            }
        }
    }
}
```

Claude is an option. When `ANTHROPIC_API_KEY` is set, the agent calls the Messages API with the Ktor client; otherwise it keeps the scripted model:

<!-- source: chat-agent/src/main/kotlin/com/acme/chat/agent/ClaudeModel.kt -->
```kotlin
fun selectModel(
    env: Map<String, String>,
    newClient: () -> HttpClient = {
        HttpClient(OkHttp) {
            install(HttpTimeout) {
                connectTimeoutMillis = 10_000
                socketTimeoutMillis = 90_000
                requestTimeoutMillis = 90_000
            }
        }
    },
): ModelChoice {
    val apiKey = env["ANTHROPIC_API_KEY"]
    if (apiKey.isNullOrBlank()) return ModelChoice("scripted model", scriptedModel())
    val modelId = env["AI_CLAUDE_MODEL"]?.takeIf { it.isNotBlank() } ?: DEFAULT_CLAUDE_MODEL
    return ModelChoice("Claude model $modelId", claudeModel(apiKey, modelId, newClient()))
}
```

Check: `env -u ANTHROPIC_API_KEY ./gradlew -p samples/brand-chatbot :chat-agent:run` prints `Chat agent on port 8090 using the scripted model`. Stop it with Ctrl+C.

## 9. The chat app

`chat-app` is a Compose chat screen. It builds one `SurfaceHost` per conversation in `ValidationMode.STRICT`, so a message that does not fit the catalog is refused before it is drawn. A tapped component produces an `Action`; the interceptor sends it to the agent as an `action` frame and consumes it:

<!-- source: chat-app/src/main/kotlin/com/acme/chat/ChatClient.kt -->
```kotlin
fun toUserTurn(send: (String) -> Unit): ActionInterceptor = ActionInterceptor { action ->
    val actionJson = A2uiJson.encodeToJsonElement(A2uiMessageSerializer, action).jsonObject
    send(encodeFrame(ClientFrame.ActionTaken(actionJson)))
    null
}
```

<!-- source: chat-app/src/main/kotlin/com/acme/chat/ChatClient.kt -->
```kotlin
    val host =
        SurfaceHost(
            registrations,
            validationMode = ValidationMode.STRICT,
            actionInterceptors = listOf(toUserTurn { pending.trySend(it) }),
        )
```

The screen draws bot text in bubbles and every created surface inline with `SduiSurface`, inside the one theme entry point:

<!-- source: chat-app/src/main/kotlin/com/acme/chat/ChatScreen.kt -->
```kotlin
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
```

The app reads the catalog and its types file from its assets and passes both to the client, which builds the STRICT validator:

<!-- source: chat-app/src/main/kotlin/com/acme/chat/MainActivity.kt -->
```kotlin
        val catalog = assets.open("catalog.json").bufferedReader().use { it.readText() }
        val types = assets.open("anysdui_types.brand.json").bufferedReader().use { it.readText() }
        val basicCatalog =
            assets.open("compose-basic-catalog.json").bufferedReader().use { it.readText() }
        val client = ChatClient(catalog, types, basicCatalog, lifecycleScope)
```

<!-- source: chat-app/src/main/kotlin/com/acme/chat/ChatClient.kt -->
```kotlin
            CatalogRegistration(
                BrandRenderer,
                CatalogValidator.fromJsonString(catalogJson, typesJson),
            )
```

The design-system variant is chosen at build time by two lines of `chat-app/build.gradle.kts`: the dependency, and the catalog copy that runs before every build.

<!-- source: chat-app/build.gradle.kts -->
```kotlin
    implementation(project(":acme-sdui-$acmeVariant"))
```

<!-- source: chat-app/build.gradle.kts -->
```kotlin
tasks.named("preBuild") { dependsOn(rootProject.tasks.named("syncAcmeCatalog")) }
```

Check: `./gradlew -p samples/brand-chatbot :chat-app:assembleDebug` (or with `-Pacme.variant=kmp`), then `unzip -p samples/brand-chatbot/chat-app/build/outputs/apk/debug/chat-app-debug.apk assets/catalog.json` contains the catalog id, and `assets/anysdui_types.brand.json` is in the APK too.

## 10. Run and test

1. Start the agent: `./gradlew -p samples/brand-chatbot :chat-agent:run`.
2. Install the app on an emulator with `./gradlew -p samples/brand-chatbot :chat-app:installDebug`. The app connects to `ws://10.0.2.2:8090/chat`, which is the emulator's name for your computer.
3. Say hello, tap "Running shoes", tap Buy: the agent answers with an order status and a delivery note field.

The tests run the same conversation without an emulator: `./gradlew -p samples/brand-chatbot :chat-agent:test :chat-app:testDebugUnitTest`. They drive the scripted conversation through the agent, check that every A2UI part passes `parseResponse`, draw the scripted surfaces on the KMP variant with `anysdui-compose-testing`, compare the two variants' catalogs, pin the Claude request, and check that this page matches the sources.

To talk to Claude instead, export your key in the shell that starts the agent (`export ANTHROPIC_API_KEY=<your key>`; never write it into a file) and set `AI_CLAUDE_MODEL` to change the model. The agent prints which model it uses and never prints the key.

The sample agent is a local demo, not something to deploy as it is. It listens on `127.0.0.1` only and has no authentication, so do not expose it. It also has only basic limits: a WebSocket frame is at most 1 MiB, user text is cut at 4,000 characters, and only the newest 20 turns go to the model. A production agent needs authentication, rate limits and its own bounds.

## 11. Troubleshooting

- **`SDK location not found`**: a `-p` build reads no root `local.properties`; export `ANDROID_HOME` (step 1).
- **Gradle runs out of Metaspace**: keep the `org.gradle.jvmargs` of the sample's `gradle.properties`.
- **The app says the agent is not reachable**: start `:chat-agent:run` first; on a physical device run `adb reverse tcp:8090 tcp:8090` and change `AGENT_URL` to `ws://127.0.0.1:8090/chat`; do not use your computer's LAN address. The network security config allows cleartext traffic to `10.0.2.2` and `127.0.0.1` only.
- **`catalog.bundle.json is not on the classpath`**: run `syncAcmeCatalog`, or start the agent through Gradle.
- **The model's reply is refused**: the agent sends the refusal back once and then apologises. The cause is usually in the catalog the model reads: tighten the `@SduiUsage` text or add an `@SduiExample` for the component it got wrong.
- **A surface id is reused**: a reused `surfaceId` is refused. The instructions ask for a new id per message.
- **`Unknown color token`**: the model named a colour the catalog does not declare. The five brand tokens are accepted on `AcmeText.color` (step 5); if your own tokens are refused, check that the app passes `anysdui_types.<slug>.json` to `fromJsonString` and that the agent loads `catalog.bundle.json`, not `catalog.json`.

## 12. Next steps

- Serve the agent over A2A instead of this chat envelope: [Over A2A](../agent-sdk/index.md#over-a2a).
- For a large design system, show the model one component at a time with `CatalogLookup`: [One component at a time](../agent-sdk/index.md#one-component-at-a-time).
- Test your own components on a real surface: [Testing catalog components](../guides/catalog/testing.md#testing-catalog-components).
