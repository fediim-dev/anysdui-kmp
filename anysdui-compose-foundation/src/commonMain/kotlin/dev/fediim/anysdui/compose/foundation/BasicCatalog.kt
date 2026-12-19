package dev.fediim.anysdui.compose.foundation

import dev.fediim.anysdui.annotations.SduiCatalog

/**
 * Catalog identity of the A2UI v1.0 basic catalog, rendered in Material 3 style.
 *
 * [Invariant] The id is upstream's URL verbatim, and every upstream component's schema equals
 * upstream's (`BasicCatalogSchemaTest`); do not add a property upstream does not declare to one.
 * The catalog also holds five extras upstream does not have: `Box`, `Spacer`, `FlowRow`,
 * `FlowColumn` and `ThemeScope`.
 */
@SduiCatalog(catalogId = "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json")
object BasicCatalog

/** Text size and emphasis. */
enum class TextVariant {
    /** Small secondary text. */
    Caption,
    /** Regular body text. */
    Body,
}

/** How an image fills its box, as CSS `object-fit`. */
enum class ImageFit {
    /** Scaled to fit inside the box, keeping its aspect ratio. */
    Contain,
    /** Scaled to cover the box, cropping the overflow. */
    Cover,
    /** Stretched to the box, ignoring its aspect ratio. */
    Fill,
    /** Drawn at its own size. */
    None,
    /** The smaller of `none` and `contain`. */
    ScaleDown,
}

/** Size and shape preset of an image. */
enum class ImageVariant {
    /** A 24 dp square. */
    Icon,
    /** A 40 dp circle. */
    Avatar,
    /** A 96 dp square. */
    SmallFeature,
    /** The available width (320 dp where it is unbounded), 160 dp high. */
    MediumFeature,
    /** The available width (320 dp where it is unbounded), 240 dp high. */
    LargeFeature,
    /** The available width (320 dp where it is unbounded), 200 dp high. */
    Header,
}

/** Main-axis placement of a Row's children. */
enum class RowJustify {
    /** Packed in the centre. */
    Center,
    /** Packed at the end. */
    End,
    /** Equal space around each child. */
    SpaceAround,
    /** First and last child at the edges, equal space between. */
    SpaceBetween,
    /** Equal space between children and at the edges. */
    SpaceEvenly,
    /** Packed at the start. */
    Start,
    /** Same as `start`: along the row a child grows only through its `weight`. */
    Stretch,
}

/** Main-axis placement of a Column's children. */
enum class ColumnJustify {
    /** Packed at the top. */
    Start,
    /** Packed in the centre. */
    Center,
    /** Packed at the bottom. */
    End,
    /** First and last child at the edges, equal space between. */
    SpaceBetween,
    /** Equal space around each child. */
    SpaceAround,
    /** Equal space between children and at the edges. */
    SpaceEvenly,
    /** Same as `start`: along the column a child grows only through its `weight`. */
    Stretch,
}

/** Cross-axis placement of a Row's or List's children. */
enum class CrossAlign {
    /** At the start of the cross axis. */
    Start,
    /** Centred on the cross axis. */
    Center,
    /** At the end of the cross axis. */
    End,
    /** Children fill the cross axis: in a row they are as tall as the tallest child. */
    Stretch,
}

/** Horizontal placement of a Column's children. */
enum class ColumnAlign {
    /** Centred horizontally. */
    Center,
    /** At the end. */
    End,
    /** At the start. */
    Start,
    /** Children are as wide as the column. */
    Stretch,
}

/** Direction a List lays its children out in. */
enum class ListDirection {
    /** Top to bottom. */
    Vertical,
    /** Start to end. */
    Horizontal,
}

/** Orientation of a Divider line. */
enum class DividerAxis {
    /** A horizontal line. */
    Horizontal,
    /** A vertical line. */
    Vertical,
}

/** Visual weight of a Button. */
enum class ButtonVariant {
    /** A standard button with a tonal fill. */
    Default,
    /** The main call to action, with a solid fill. */
    Primary,
    /** No border or background; reads like a link. */
    Borderless,
}

/** Kind of text a TextField takes. */
enum class TextFieldVariant {
    /** Several lines of text. */
    LongText,
    /** A number, with a numeric keyboard. */
    Number,
    /** One line of text. */
    ShortText,
    /** A secret such as a password; the characters are hidden. */
    Obscured,
}

/** How many options a ChoicePicker lets the user select. */
enum class ChoiceVariant {
    /** Any number of options. */
    MultipleSelection,
    /** At most one option at a time. */
    MutuallyExclusive,
}

/** How a ChoicePicker draws its options. */
enum class ChoiceDisplayStyle {
    /** A list of check boxes or radio buttons. */
    Checkbox,
    /** A wrapping row of chips. */
    Chips,
}
