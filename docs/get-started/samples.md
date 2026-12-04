# Samples & Wire Scenarios

Explore runnable open-source sample projects built on the `1.0.0-alpha05` SDK, alongside the A2UI v1.0 wire protocol scenario mechanics.

<figure>
<video src="../../assets/media/counter-web.webm" poster="../../assets/media/counter-web.poster.png" autoplay muted loop playsinline aria-label="AnySDUI Studio showing a profile card with an Increment button and a count that rises to 3">The clip is not available in this build.</video>
<figcaption>The counter scenario: the Increment button updates the count over the live WebSocket.</figcaption>
</figure>

<figure>
<video src="../../assets/media/form-web.webm" poster="../../assets/media/form-web.poster.png" autoplay muted loop playsinline aria-label="AnySDUI Studio showing an email field and a Submit button with the status Submitted">The clip is not available in this build.</video>
<figcaption>The form scenario: a valid email is submitted and the server answers Submitted.</figcaption>
</figure>

<figure markdown="1">
<div class="live-gallery" data-gallery-id="counter" markdown="1">
<video src="../../assets/media/gallery-counter-web.webm" poster="../../assets/media/gallery-counter-web.poster.png" autoplay muted loop playsinline aria-label="AnySDUI web viewer showing the counter gallery entry">The clip is not available in this build.</video>
<button type="button">Load live view</button>
</div>
<figcaption>The live gallery&#x27;s counter entry, rendered by the web viewer.</figcaption>
</figure>

<figure markdown="1">
<div class="live-gallery" data-gallery-id="form" markdown="1">
<video src="../../assets/media/gallery-form-web.webm" poster="../../assets/media/gallery-form-web.poster.png" autoplay muted loop playsinline aria-label="AnySDUI web viewer showing the form gallery entry">The clip is not available in this build.</video>
<button type="button">Load live view</button>
</div>
<figcaption>The live gallery&#x27;s form entry, rendered by the web viewer.</figcaption>
</figure>

## Standalone Sample Projects

The samples live in [anysdui-samples](https://github.com/fediim-dev/anysdui-samples). Run the commands below from its root; until AnySDUI is on Maven Central, run `make publish-local` in this repository first.

| Sample | What it shows | How to run |
|---|---|---|
| **[Compose Multiplatform Quickstart](https://github.com/fediim-dev/anysdui-samples/tree/main/compose-quickstart)** | Standalone Compose Multiplatform sample rendering multi-catalog SDUI (`material3`, `basic`, `charts`, `markdown`), offline A2UI v1.0 fixtures, strict ingress validation, and dynamic DTCG brand theme swapping across Desktop and Web Wasm. | Run `./gradlew -p compose-quickstart run` (Desktop) or `./gradlew -p compose-quickstart wasmJsBrowserDevelopmentRun` (Web Wasm) |
| **[Brand Design-System Chatbot](https://github.com/fediim-dev/anysdui-samples/tree/main/brand-chatbot)** | Wrapping a binary Android/KMP design system, hosting `anysdui-agent` on Ktor WebSockets (`/chat`), and rendering `SduiSurface` responses inside a Compose chat app. | Follow the [Design-System Chatbot Tutorial](../tutorials/design-system-chatbot.md) or run `./gradlew -p brand-chatbot :chat-agent:test` |
| **[Python ADK + A2UI v1.0 Agent](https://github.com/fediim-dev/anysdui-samples/tree/main/adk-a2ui-agent)** | Scripted Google ADK agent serving A2UI v1.0 payloads over A2A 0.3 (`a2ui-agent-sdk` 0.10.0) without requiring live model keys. | Run `uv` inside `adk-a2ui-agent` (see the sample's README) |

To try interactive AI screen generation and preview rooms without building a sample locally, open the **[Live Hosted BYOK Studio Demo](https://studio.anysdui.dev)**.

---

## A2UI v1.0 Wire Scenarios (Counter & Form)

The reference **Counter** and **Form** scenarios demonstrate the core A2UI v1.0 message sequences between an agent/server (such as **Self-Hosted Studio Pro** on `/a2ui?scenario=counter` or `?scenario=form`, or your own `anysdui-agent` server) and a `SurfaceHost` renderer.

---

### Scenario 1: Counter

Demonstrates a stateful counter where clicks trigger an `action` payload back to the backend, which mutates state and streams an incremental `updateDataModel` delta.

#### 1. Initial Surface Creation (`CreateSurface` & `UpdateComponents`)

On connection, the agent sends `CreateSurface` followed by `UpdateComponents` defining a surface anchored by `"counter_card"`:

```kotlin
createSurface(
    surfaceId = "main_surface",
    catalogId = "urn:anysdui:compose-material3:1.12.0-alpha03"
)

updateComponents(surfaceId = "main_surface") {
    component("counter_card", "M3Card") {
        prop("elevation", 4)
        prop("cornerRadius", 16)
        prop("content") { ref("card_column") }
    }

    component("card_column", "M3Column") {
        prop("padding", 24)
        prop("spacing", 16)
        prop("horizontalAlignment", "CenterHorizontally")
        prop("children") { refs("counter_title", "counter_value", "increment_button") }
    }

    component("counter_title", "M3Text") {
        prop("text", "Interactive Counter")
        prop("style", "headlineMedium")
    }

    // Dynamic binding to /count in DataModel
    component("counter_value", "M3Text") {
        prop("text") { path("/count") }
        prop("style", "displayLarge")
    }

    component("increment_button", "M3Button") {
        prop("text", "Increment")
        action("onClick", name = "increment")
    }
}
```

#### 2. Initial Data Payload (`UpdateDataModel`)

```json
{
  "version": "v1.0",
  "updateDataModel": {
    "surfaceId": "main_surface",
    "path": "/",
    "value": { "count": 0 }
  }
}
```

#### 3. User Interaction (`Action`)

When the user taps **Increment**, the client dispatches an `Action`:

```json
{
  "version": "v1.0",
  "action": {
    "name": "increment",
    "surfaceId": "main_surface",
    "sourceComponentId": "increment_button",
    "timestamp": "2026-10-01T12:00:00Z",
    "context": {}
  }
}
```

#### 4. Server State Update (`UpdateDataModel`)

The agent increments its session counter and replies with an incremental `updateDataModel` patch, updating `counter_value` reactively without resending the component tree:

```json
{
  "version": "v1.0",
  "updateDataModel": {
    "surfaceId": "main_surface",
    "path": "/count",
    "value": 1
  }
}
```

---

### Scenario 2: Interactive Registration Form

Demonstrates **two-way input state binding** and agent-side validation answered with `updateDataModel` (A2UI v1.0 actions are fire-and-forget).

#### 1. Form Component Tree

```kotlin
updateComponents(surfaceId = "main_surface") {
    component("email_input", "M3TextField") {
        prop("label", "Email Address")
        // Two-way binding: typing updates client DataModel at /form/email locally
        prop("value") { path("/form/email") }
    }

    component("submit_btn", "M3Button") {
        prop("text", "Register")
        action("onClick", name = "submit_form") {
            // Evaluates /form/email at the moment of the click
            context("email") { path("/form/email") }
        }
    }

    component("status_text", "M3Text") {
        prop("text") { path("/form/status") }
    }
}
```

#### 2. Two-Way Local Binding Flow

```mermaid
sequenceDiagram
    participant User
    participant M3TextField as TextField (Client)
    participant DataModel as Client DataModel
    participant Agent as Agent / Backend

    User->>M3TextField: Types "john@example.com"
    M3TextField->>DataModel: Update "/form/email" locally
    Note over M3TextField,DataModel: Instant recomposition, zero network latency

    User->>M3TextField: Clicks "Register"
    M3TextField->>DataModel: Resolve context.email from "/form/email"
    DataModel->>Agent: Send Action(name="submit_form", context={"email": "john@example.com"})
    Agent-->>DataModel: UpdateDataModel(path="/form/status", value="Welcome!")
```

1. **Zero-Latency Typing**: Every keystroke updates `/form/email` locally without network round-trips.
2. **Submission Payload**: Clicking **Register** snapshots `/form/email` into the `Action` context:

    ```json
    {
      "version": "v1.0",
      "action": {
        "name": "submit_form",
        "surfaceId": "main_surface",
        "sourceComponentId": "submit_btn",
        "timestamp": "2026-10-01T12:05:00Z",
        "context": {
          "email": "invalid-email"
        }
      }
    }
    ```

3. **Validation Response**: When validation fails (e.g., invalid email syntax), the agent writes the message into `/form/status`:

    ```json
    {
      "version": "v1.0",
      "updateDataModel": {
        "surfaceId": "main_surface",
        "path": "/form/status",
        "value": "Please enter a valid email address."
      }
    }
    ```
