---
description: Draw line, bar and pie charts and sparklines on all six targets.
---

# 17. The charts catalog

<figure>
<img src="../../../assets/media/gallery-charts-web.poster.png" alt="AnySDUI web viewer showing the charts gallery entry">
<figcaption>The live gallery&#x27;s charts entry, rendered by the web viewer.</figcaption>
</figure>

## Install

1. Add `dev.fediim:anysdui-compose-charts`. It draws with Vico on Android, Desktop, iOS and Web; no target needs more.

## Use

1. Register `ComposeChartsRenderer` with a validator built from `contract/catalogs/compose-charts-catalog.json`, and advertise `urn:anysdui:compose-charts:1.0.0` in `supportedCatalogIds`.
2. Send a surface that binds a chart to the data model, as in `contract/catalogs/compose-charts/examples/line-chart-sales.json`, then write the numbers with `updateDataModel`.

Details: [The charts catalog](charts.md#the-charts-catalog).

## Test

1. Run the catalog's render, bounds and interaction tests:

    ```bash
    ./gradlew :anysdui-compose-charts:jvmTest
    ```

2. Run the vendored-catalog checks with `make test-protocol`.

---

## In depth

### The charts catalog

`anysdui-compose-charts` (`urn:anysdui:compose-charts:1.0.0`) draws `LineChart`, `BarChart`, `PieChart` and `Sparkline` with [Vico](https://github.com/patrykandpatrick/vico) 3.4.0 on all six targets. Add `dev.fediim:anysdui-compose-charts`, register `ComposeChartsRenderer` (package `dev.fediim.anysdui.compose.charts.anysdui.generated`) with a validator built from `contract/catalogs/compose-charts-catalog.json`, and advertise the id in `supportedCatalogIds`. The companion app registers it, and the server lists it in its A2A agent card.

**Binding series.** Each chart reads its numbers through one `JsonElement` parameter that is a literal array or a `{"@path": …}` binding, so an agent binds a whole series and updates it with `updateDataModel`:

```json
{"id": "root", "component": "LineChart", "label": "Monthly sales by region",
 "series": {"@path": "/sales/series"}, "xLabels": {"@path": "/sales/months"},
 "modifier": [{"type": "fillMaxWidth"}, {"type": "size", "height": 220}]}
```

A series is `{"name": …, "values": […]}`. `BarChart` takes `categories`, `PieChart` takes `slices` of `{"label": …, "value": …}`, and `Sparkline` takes a plain array of `values`. Give each chart an explicit height through its modifier.

**Bounds.** A chart draws at most 12 series, 500 points per series and sparkline, and 50 slices. Names and labels are cut to 64 characters, and every number must be a JSON number of at most 1e15 in absolute value. The catalog schema states the array limits, but STRICT validation does not check them for data bound by a path or inlined in the tree, so the renderer cuts larger data and reports it. Each cut reports one diagnostic through `SduiDiagnostics` for each count and pass, for example `AnySDUI: LineChart draws the first 12 of 13 series.`, which names counts and never the data. A bound `series` that holds no data yet draws an empty box that keeps its size and `label`. A chart whose legend fills it draws without throwing.

**A gap is bridged, never a break.** A value that is not a plain JSON number (a string, `null`, `NaN`, a number above the bound) is a gap that keeps its x position, and the line is drawn through it to the next value. A series with no value at all is dropped together with its legend entry; the others keep their colours in order. `PieChart` keeps the first 50 entries, drops any that is negative, 0, not a number or above the bound, and then draws the largest first. In a box of limited height, a legend that would leave the circle less than 48 dp (or half the box, if that is less) is cut there, so the circle always draws.

**Selection carries no index.** `onPointSelected` and `onBarSelected` fire when a tap selects a point or bar and shows its marker; a second tap on the same one clears the marker and sends nothing, and a data update never sends an action. `onSliceSelected` fires on every tap on the pie, because Vico has no slice hit-testing (observed on 3.3.1). None of the actions says which point, bar or slice was selected, and `Sparkline` is not interactive.

**The `label`** is the chart's `contentDescription`: a screen reader announces it for the whole chart. Write what the chart shows, not how it looks.

**For the AI helper**, the server holds the charts catalog as a supplemental catalog, like the 3D one: a node uses `LineChart` or the others only by naming `"@catalogId": "urn:anysdui:compose-charts:1.0.0"`, and the writer never picks charts as its primary catalog.

