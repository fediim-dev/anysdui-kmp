# Guides

Build, extend and ship server-driven screens.

<div class="grid cards" markdown>

- **[Build your catalog](catalog/annotate-components.md)**

    Annotate components, generate the catalog and theme it.

- **[Render on the client](client/render-a-surface.md)**

    Show a server-driven surface in a Compose app.

- **[Catalogs](catalogs/basic.md)**

    Add the Foundation, Material, Material3, basic, charts, Cupertino, Markdown, 3D, XR and MCP catalogs and the media players.


    Drive surfaces from a server, an A2A agent or the Kotlin agent SDK.


    The companion app, the Playground, the Playground server and the live gallery.

- **[Test and release](release/conformance-suites.md)**

    Run the conformance suites and publish the libraries.

</div>

This guide explains how to use AnySDUI-KMP across three roles: annotating native design system components, integrating the rendering canvas into your client application, and building interactive UI flows on the server.

Each section takes one feature from nothing to a verified result in three numbered parts: **Install**, **Use**, **Test**. The steps give the order and the commands; the reference for every option is the page each section links under "Details".

| # | Feature | What you get |
|---|---|---|
| 1 | [Consuming the published libraries](../get-started/quickstart.md#1-consuming-the-published-libraries) | The `dev.fediim` artifacts in another Gradle build |
| 2 | [Catalog generation](catalog/generate-catalog.md) | A renderer and a `catalog.json` from annotated composables |
| 3 | [Rendering a surface](client/render-a-surface.md) | A server-driven screen in a Compose Multiplatform app |
| 4 | [Multiple catalogs on one surface](client/multiple-catalogs.md) | Components of several catalogs in one tree |
| 5 | [The A2UI basic catalog](catalogs/basic.md) | The 18 upstream A2UI v1.0 components |
| 6 | [Runtime theming](catalog/theming.md) | A theme the host sets and an agent may change |
| 7 | [Importing design tokens](catalog/design-tokens.md) | A `ThemeSpec` from DTCG or AGenUI tokens |
| 8 | Server scenarios | A Ktor server that drives a surface |
| 9 | Serving A2A 1.0 | The server as an A2A agent |
| 10 | The companion app | A client for fixtures, live scenarios, Playground rooms and A2A agents |
| 11 | [The Playground editor](tools/playground.md) | A visual editor synced to paired devices |
| 12 | The AI helper | Layouts generated and edited by a model in the Playground |
| 13 | [The 3D catalog](catalogs/3d.md) | `Model3D` on Android, iOS, Web and Desktop |
| 14 | The Kotlin agent SDK | Prompting, parsing and validating A2UI in your own agent; [integrating it](../agent-sdk/integration.md) with your stack |
| 15 | Agent skills | `SKILL.md` files that teach an agent each catalog |
| 16 | [The conformance suites](release/conformance-suites.md) | Proof of what the protocol and runtime accept |
| 17 | [The charts catalog](catalogs/charts.md) | `LineChart`, `BarChart`, `PieChart` and `Sparkline` on all six targets |
| 18 | [The Cupertino catalog](catalogs/cupertino.md) | iOS-style `CupertinoSwitch`, `CupertinoSegmentedControl`, `CupertinoSlider`, `CupertinoButton`, `CupertinoActivityIndicator`, `CupertinoAlertDialog`, `CupertinoNavigationBar`, `CupertinoToolbar`, `CupertinoTabBar`, `CupertinoTabBarItem`, `CupertinoBadge`, `CupertinoBadgedBox`, `CupertinoSidebar`, `CupertinoSidebarItem`, `CupertinoModalSidebar`, `CupertinoListRow`, `CupertinoPullDownMenu`, `CupertinoPullDownMenuItem`, `CupertinoSheet`, `CupertinoTooltipBox`, `CupertinoTooltip`, `CupertinoToast`, `CupertinoToastHost`, `CupertinoProgressView`, `CupertinoMultiSegmentedControl`, `CupertinoFloatingButton`, `CupertinoChip` and `CupertinoScaffold` on all six targets |
| 19 | [The media players](catalogs/media.md) | `Video` and `AudioPlayer` of the basic catalog on Android, iOS and the web |
| 20 | [The XR catalog](catalogs/xr.md) | The opt-in spatial computing and Android XR catalog |
| 21 | [The MCP catalog](catalogs/mcp.md) | The `McpApp` component and the `callMcpTool` function |
| 22 | [Testing catalog components](catalog/testing.md) | Components of your catalog tested on a real surface with `anysdui-compose-testing` |
| 23 | [A manual catalog](catalog/manual-catalog.md) | A catalog declared in code instead of with KSP |
| 24 | [The Foundation catalog](catalogs/foundation.md) | Unstyled `Row`, `Column`, `BasicText`, `Tabs` and 13 more components |
| 25 | [The Material catalog](catalogs/material.md) | 20 Material 2 components, such as `M2Button` and `M2TextField` |
| 26 | [The Material3 catalog](catalogs/material3.md) | 60 Material 3 components, such as `M3Button` and `M3Scaffold` |
| 27 | [The Markdown catalog](catalogs/markdown.md) | The `Markdown` component and the `Markdown` composable: headings, lists, quotes, code, tables and confirmed links |
| 28 | The live gallery | The docs' seed surfaces, rendered live and reloaded on save in dev mode |

A Gradle test command passes when it prints `BUILD SUCCESSFUL`; a failing test names its class and the run prints `BUILD FAILED`. A part marked **Manual** has no automated end-to-end test: the unit tests listed before it cover the logic, and the manual steps cover the device, browser or model.

