# Theme reference types

## Theme References
Exposes theme tokens in `catalog.json` and extension profile schemas for validation and type-safe decoding:

### `ColorRef`
Accepts either an explicit hex code (`#RRGGBB`, or 8 digits read alpha first, `#AARRGGBB`) or a scanned theme-color token name, with an optional `alpha` multiplier in `[0.0, 1.0]`:
```json
"color": { "type": "color", "value": "primary" }
"color": { "type": "color", "value": "#FF6750A4", "alpha": 0.8 }
```

### `TypographyRef`
Accepts a scanned typography text-style token name:
```json
"style": { "type": "typography", "value": "titleLarge" }
```

### `IconRef`
Accepts a scanned vector icon identifier:
```json
"icon": { "type": "icon", "value": "favorite" }
```

### `DimenRef`
Accepts a raw non-negative numeric literal in `dp` or a typed dimension token object:
```json
"padding": 16.0
"padding": { "type": "dimen", "value": "lg" }
```

### `ShapeRef`
Defines component geometry via a catalog shape token, rounded corner radii in `dp`, circle, or rectangle. Catalogs declaring `@SduiTheme(ResType.SHAPE)` (such as `compose-material3` via `Material3Shapes`: `extraSmall`, `small`, `medium`, `large`, `extraLarge`) expose their tokens under the typed shape reference:
```json
"shape": { "type": "shape", "value": "medium" }
"shape": { "type": "roundedCorner", "all": 8.0 }
"shape": { "type": "roundedCorner", "topStart": 16.0, "topEnd": 16.0 }
"shape": { "type": "circle" }
"shape": { "type": "rectangle" }
```
A `roundedCorner` that sets `all` uses it for every corner and ignores the four corner properties; a missing corner is 0. A theme's shape token follows the same rule.

### `ElevationRef`
Accepts a raw non-negative numeric shadow depth in `dp` or a typed elevation token object:
```json
"elevation": 4.0
"elevation": { "type": "elevation", "value": "level2" }
```

### `BrushRef`
Defines gradient or solid brush fills:
- **`solid`**: Maps to a nested `ColorRef`.
- **`linearGradient`**: Colors, optional stops `[0.0, 1.0]`, angle in degrees, or start/end coordinates. `angleDegrees` follows CSS `linear-gradient(<angle>)`: 0 points up, 90 points right, and angles grow clockwise; the gradient line passes through the centre and is long enough that the first and last stops fall on the corners. The angle is used only when `startX`, `startY`, `endX` and `endY` are all absent; with any of them set the coordinates are used and the angle is ignored. With none of the five, the gradient runs from the top-left to the bottom-right corner.
- **`radialGradient`**: Colors, optional stops, center coordinates, and radius in pixels/dp.
- **`sweepGradient`**: Colors, optional stops, and center coordinates.
- **`shader`**: a built-in runtime shader named by `preset` (`liquidGradient`, `aurora`, `radialGlow`, `diagonalStripes` or `noiseGrain`), with 2 to 4 `colors`, optional `uniforms` (only the preset's own, each inside its range: liquidGradient `scale` 0.25..4 and `distortion` 0..1; aurora `intensity` 0..1 and `scale` 0.25..4; radialGlow `centerX` and `centerY` 0..1 and `radius` 0.05..2 as a fraction of the shorter side; diagonalStripes `angleDegrees` -180..180 and `count` 1..64; noiseGrain `amount` 0..1 and `scale` 0.25..4), `speed` 0..10 (a multiplier of seconds; 0, the default, is a static frame, and reduced motion also draws a static frame) and a `fallback` ColorRef. Where the platform cannot run runtime shaders (Android below API 33, or a target without them) the brush draws `fallback` as a solid color, else a linear gradient of `colors`, and reports one diagnostic per preset.
- **`shader` with `source`**: the custom form takes only `type`, `source`, `uniforms` and `fallback` (no `preset`, `colors` or `speed`). `source` is a non-empty AGSL/SkSL program of at most 8192 characters whose entry point is `half4 main(float2 p)`; it has no `u_size` or `u_time`. `uniforms` holds at most 32 entries named `[A-Za-z_][A-Za-z0-9_]*`, each name at most 64 characters: a number is a `float` uniform and a ColorRef is a premultiplied `float4`. `fallback` is a ColorRef or a `linearGradient`, `radialGradient` or `sweepGradient` BrushRef. The source runs only when the host opts in with `SurfaceHost(allowCustomShaderSource = true)`; otherwise, and when the source is over the caps or does not compile, or where the platform cannot run runtime shaders (Android below API 33), the brush draws `fallback` and reports one diagnostic. The caps bound the program's size, not its per-pixel cost. Limits are in `ValidationLimits.kt`; see [SECURITY.md](https://github.com/fediim-dev/anysdui-kmp/blob/main/SECURITY.md) for the trust model.
- **`meshGradient`**: a mesh of `rows` by `columns` patches, each 1 to 4, so `(rows + 1) * (columns + 1)` vertices. `colors` holds one ColorRef per vertex, row-major, so exactly that many (4 to 25); `positions`, when given, holds one `[x, y]` per vertex in `0..1` of the box, in the same order, and when omitted the vertices lie on an even grid. `bicubic` (default `false`) smooths the mixing between vertices. A color that does not resolve is transparent at its own vertex, and the other vertices keep their colors. The renderer mixes colors the way the platform's mesh gradient does, which is not an sRGB blend. It rasterises one software bitmap of 256 by 256 pixels per brush, whatever the size of the box, and scales it to the box with linear sampling, so a sharp fold looks soft on a large box and resizing a box costs no new rasterisation. A ninth mesh brush on one surface draws a linear gradient of the first and last colors instead; the bound is per surface, not per process. A brush whose rasterisation fails on the platform draws that gradient too, with one diagnostic. The Playground editor shows a mesh brush as Solid, and a color edit there replaces the mesh. The shader preset that was called `meshGradient` is now `liquidGradient`.
```json
"background": {
  "type": "linearGradient",
  "colors": [
    { "type": "color", "value": "primary" },
    { "type": "color", "value": "surface" }
  ],
  "stops": [0.0, 1.0],
  "angleDegrees": 45.0
}
```

### `BorderRef`
Defines border stroke styling with stroke width in `dp` and either a `color` or `brush`:
```json
"border": {
  "width": 1.5,
  "color": { "type": "color", "value": "primary" }
}
```

### `FontWeightRef`
Defines font weight as an integer value in range `[100, 900]`:
```json
"fontWeight": 700
```

### `TextStyleOverride`
Allows fine-grained text styling adjustments over an optional base `TypographyRef`:
```json
"style": {
  "base": { "type": "typography", "value": "bodyMedium" },
  "color": { "type": "color", "value": "primary" },
  "fontSize": 14.0,
  "fontWeight": 600,
  "lineHeight": 20.0,
  "letterSpacing": 0.25,
  "textAlign": "Start",
  "textDecoration": "None"
}
```

