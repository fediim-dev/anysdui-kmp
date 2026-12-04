package dev.fediim.anysdui.validation.catalog

import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.catalog.SchemaType.AllOf
import dev.fediim.anysdui.validation.catalog.SchemaType.ArrayOf
import dev.fediim.anysdui.validation.catalog.SchemaType.EnumOf
import dev.fediim.anysdui.validation.catalog.SchemaType.FormatsWhenString
import dev.fediim.anysdui.validation.catalog.SchemaType.ObjectOf
import dev.fediim.anysdui.validation.catalog.SchemaType.OneOf
import dev.fediim.anysdui.validation.catalog.SchemaType.Primitive
import dev.fediim.anysdui.validation.catalog.SchemaType.Ref
import kotlinx.serialization.json.JsonPrimitive

// Enum value lists and properties that several components declare identically.

private val justifyValues =
    listOf("center", "end", "spaceAround", "spaceBetween", "spaceEvenly", "start", "stretch")

private val alignValues = listOf("start", "center", "end", "stretch")

private val columnJustifyValues =
    listOf("start", "center", "end", "spaceBetween", "spaceAround", "spaceEvenly", "stretch")

private val columnAlignValues = listOf("center", "end", "start", "stretch")

private val directionValues = listOf("vertical", "horizontal")

private val weightProperty = Property("weight", Ref(weightType))

private val childrenProperty =
    Property(
        "children",
        Ref(childListType),
        "Defines the children. Use an array of strings for a fixed set of children, or a template object to generate children from a data list. Children cannot be defined inline, they must be referred to by ID.",
        required = true,
    )

private val checksProperty =
    Property(
        "@checks",
        ArrayOf(Ref(checkRuleType, inheritsDescription = true)),
        "A list of validation check rules to perform on the component.",
    )

private val isoDateTimeString =
    AllOf(
        listOf(
            Ref(dynamicStringType, inheritsDescription = true),
            FormatsWhenString(listOf("date", "time", "date-time")),
        )
    )

/** Descriptions of the components that have one. */
internal val BASIC_COMPONENT_DESCRIPTIONS =
    mapOf(
        "Row" to
            "A layout component that arranges its children horizontally. To create a grid layout, nest Columns within this Row.",
        "Column" to
            "A layout component that arranges its children vertically. To create a grid layout, nest Rows within this Column.",
        "ChoicePicker" to "A component that allows selecting one or more options from a list.",
    )

/** The 18 components in upstream's order, which is the order of `anyComponent`. */
@AnysduiInternalApi
val BASIC_COMPONENTS: List<ComponentDecl> =
    listOf(
        ComponentDecl(
            "Text",
            listOf(
                Property(
                    "text",
                    Ref(dynamicStringType),
                    "The text content to display. While simple Markdown formatting is supported (i.e. without HTML, images, or links), utilizing dedicated UI components is generally preferred for a richer and more structured presentation.",
                    required = true,
                ),
                Property(
                    "variant",
                    EnumOf(listOf("caption", "body")),
                    "A hint for the base text style.",
                    default = JsonPrimitive("body"),
                ),
                weightProperty,
            ),
        ),
        ComponentDecl(
            "Image",
            listOf(
                Property(
                    "url",
                    Ref(dynamicStringType),
                    "The URL of the image to display.",
                    required = true,
                ),
                Property(
                    "description",
                    Ref(dynamicStringType),
                    "Accessibility text for the image.",
                ),
                Property(
                    "fit",
                    EnumOf(listOf("contain", "cover", "fill", "none", "scaleDown")),
                    "Specifies how the image should be resized to fit its container. This corresponds to the CSS 'object-fit' property.",
                    default = JsonPrimitive("fill"),
                ),
                Property(
                    "variant",
                    EnumOf(
                        listOf(
                            "icon",
                            "avatar",
                            "smallFeature",
                            "mediumFeature",
                            "largeFeature",
                            "header",
                        )
                    ),
                    "A hint for the image size and style.",
                    default = JsonPrimitive("mediumFeature"),
                ),
                weightProperty,
            ),
        ),
        ComponentDecl(
            "Icon",
            listOf(
                Property(
                    "name",
                    OneOf(
                        listOf(
                            EnumOf(
                                listOf(
                                    "accountCircle",
                                    "add",
                                    "arrowBack",
                                    "arrowForward",
                                    "attachFile",
                                    "calendarToday",
                                    "call",
                                    "camera",
                                    "check",
                                    "close",
                                    "delete",
                                    "download",
                                    "edit",
                                    "event",
                                    "error",
                                    "fastForward",
                                    "favorite",
                                    "favoriteOff",
                                    "folder",
                                    "help",
                                    "home",
                                    "info",
                                    "locationOn",
                                    "lock",
                                    "lockOpen",
                                    "mail",
                                    "menu",
                                    "moreVert",
                                    "moreHoriz",
                                    "notificationsOff",
                                    "notifications",
                                    "pause",
                                    "payment",
                                    "person",
                                    "phone",
                                    "photo",
                                    "play",
                                    "print",
                                    "refresh",
                                    "rewind",
                                    "search",
                                    "send",
                                    "settings",
                                    "share",
                                    "shoppingCart",
                                    "skipNext",
                                    "skipPrevious",
                                    "star",
                                    "starHalf",
                                    "starOff",
                                    "stop",
                                    "upload",
                                    "visibility",
                                    "visibilityOff",
                                    "volumeDown",
                                    "volumeMute",
                                    "volumeOff",
                                    "volumeUp",
                                    "warning",
                                )
                            ),
                            ObjectOf(
                                listOf(
                                    Property(
                                        "svgPath",
                                        Ref(dynamicStringType, inheritsDescription = true),
                                        required = true,
                                    )
                                )
                            ),
                            Ref(dataBindingType),
                        )
                    ),
                    "The name of the icon to display.",
                    required = true,
                ),
                weightProperty,
            ),
        ),
        ComponentDecl(
            "Video",
            listOf(
                Property(
                    "url",
                    Ref(dynamicStringType),
                    "The URL of the video to display.",
                    required = true,
                ),
                Property(
                    "posterUrl",
                    Ref(dynamicStringType),
                    "The URL of the poster image to display before the video plays.",
                ),
                weightProperty,
            ),
        ),
        ComponentDecl(
            "AudioPlayer",
            listOf(
                Property(
                    "url",
                    Ref(dynamicStringType),
                    "The URL of the audio to be played.",
                    required = true,
                ),
                Property(
                    "description",
                    Ref(dynamicStringType),
                    "A description of the audio, such as a title or summary.",
                ),
                weightProperty,
            ),
        ),
        ComponentDecl(
            "Row",
            listOf(
                childrenProperty,
                Property(
                    "justify",
                    EnumOf(justifyValues),
                    "Defines the arrangement of children along the main axis (horizontally). Use 'spaceBetween' to push items to the edges, or 'start'/'end'/'center' to pack them together.",
                    default = JsonPrimitive("start"),
                ),
                Property(
                    "align",
                    EnumOf(alignValues),
                    "Defines the alignment of children along the cross axis (vertically). This is similar to the CSS 'align-items' property, but uses camelCase values (e.g., 'start').",
                    default = JsonPrimitive("stretch"),
                ),
                weightProperty,
            ),
        ),
        ComponentDecl(
            "Column",
            listOf(
                childrenProperty,
                Property(
                    "justify",
                    EnumOf(columnJustifyValues),
                    "Defines the arrangement of children along the main axis (vertically). Use 'spaceBetween' to push items to the edges (e.g. header at top, footer at bottom), or 'start'/'end'/'center' to pack them together.",
                    default = JsonPrimitive("start"),
                ),
                Property(
                    "align",
                    EnumOf(columnAlignValues),
                    "Defines the alignment of children along the cross axis (horizontally). This is similar to the CSS 'align-items' property.",
                    default = JsonPrimitive("stretch"),
                ),
                weightProperty,
            ),
        ),
        ComponentDecl(
            "List",
            listOf(
                Property(
                    "children",
                    Ref(childListType),
                    "Defines the children. Use an array of strings for a fixed set of children, or a template object to generate children from a data list.",
                    required = true,
                ),
                Property(
                    "direction",
                    EnumOf(directionValues),
                    "The direction in which the list items are laid out.",
                    default = JsonPrimitive("vertical"),
                ),
                Property(
                    "align",
                    EnumOf(alignValues),
                    "Defines the alignment of children along the cross axis.",
                    default = JsonPrimitive("stretch"),
                ),
                weightProperty,
            ),
        ),
        ComponentDecl(
            "Card",
            listOf(
                Property(
                    "child",
                    Ref(childType),
                    "The ID of the single child component to be rendered inside the card. To display multiple elements, you MUST wrap them in a layout component (like Column or Row) and pass that container's ID here. Do NOT pass multiple IDs or a non-existent ID.",
                    required = true,
                ),
                weightProperty,
            ),
        ),
        ComponentDecl(
            "Tabs",
            listOf(
                Property(
                    "tabs",
                    ArrayOf(
                        ObjectOf(
                            listOf(
                                Property(
                                    "title",
                                    Ref(dynamicStringType),
                                    "The tab title.",
                                    required = true,
                                ),
                                Property(
                                    "child",
                                    Ref(childType),
                                    "The ID of the child component.",
                                    required = true,
                                ),
                            )
                        ),
                        minItems = 1,
                    ),
                    "An array of objects, where each object defines a tab with a title and a child component.",
                    required = true,
                ),
                weightProperty,
            ),
        ),
        ComponentDecl(
            "Modal",
            listOf(
                Property(
                    "content",
                    Ref(childType),
                    "The ID of the component to be displayed inside the modal.",
                    required = true,
                ),
                Property(
                    "trigger",
                    Ref(childType),
                    "The ID of the component that opens the modal when interacted with (e.g., a button).",
                    required = true,
                ),
                weightProperty,
            ),
        ),
        ComponentDecl(
            "Divider",
            listOf(
                Property(
                    "axis",
                    EnumOf(listOf("horizontal", "vertical")),
                    "The orientation of the divider.",
                    default = JsonPrimitive("horizontal"),
                ),
                weightProperty,
            ),
        ),
        ComponentDecl(
            "Button",
            listOf(
                checksProperty,
                Property("action", Ref(actionType, inheritsDescription = true), required = true),
                Property(
                    "child",
                    Ref(childType),
                    "The ID of the child component. Use a 'Text' component for a labeled button. Only use an 'Icon' if the requirements explicitly ask for an icon-only button.",
                    required = true,
                ),
                Property(
                    "variant",
                    EnumOf(listOf("default", "primary", "borderless")),
                    "A hint for the button style. If omitted, a default button style is used. 'primary' indicates this is the main call-to-action button. 'borderless' means the button has no visual border or background, making its child content appear like a clickable link.",
                    default = JsonPrimitive("default"),
                ),
                weightProperty,
            ),
        ),
        ComponentDecl(
            "TextField",
            listOf(
                checksProperty,
                Property(
                    "label",
                    Ref(dynamicStringType),
                    "The text label for the input field.",
                    required = true,
                ),
                Property(
                    "value",
                    Ref(dynamicStringType),
                    "The value of the text field.",
                    required = true,
                ),
                Property(
                    "placeholder",
                    Ref(dynamicStringType),
                    "The placeholder text for the input field.",
                ),
                Property(
                    "variant",
                    EnumOf(listOf("longText", "number", "shortText", "obscured")),
                    "The type of input field to display.",
                    default = JsonPrimitive("shortText"),
                ),
                weightProperty,
            ),
        ),
        ComponentDecl(
            "CheckBox",
            listOf(
                checksProperty,
                Property(
                    "label",
                    Ref(dynamicStringType),
                    "The text to display next to the checkbox.",
                    required = true,
                ),
                Property(
                    "value",
                    Ref(dynamicBooleanType),
                    "The current state of the checkbox (true for checked, false for unchecked).",
                    required = true,
                ),
                weightProperty,
            ),
        ),
        ComponentDecl(
            "ChoicePicker",
            listOf(
                checksProperty,
                Property("label", Ref(dynamicStringType), "The label for the group of options."),
                Property(
                    "variant",
                    EnumOf(listOf("multipleSelection", "mutuallyExclusive")),
                    "A hint for how the choice picker should be displayed and behave.",
                    default = JsonPrimitive("mutuallyExclusive"),
                ),
                Property(
                    "options",
                    ArrayOf(
                        ObjectOf(
                            listOf(
                                Property(
                                    "label",
                                    Ref(dynamicStringType),
                                    "The text to display for this option.",
                                    required = true,
                                ),
                                Property(
                                    "value",
                                    Primitive("string"),
                                    "The stable value associated with this option.",
                                    required = true,
                                ),
                            )
                        )
                    ),
                    "The list of available options to choose from.",
                    required = true,
                ),
                Property(
                    "value",
                    Ref(dynamicStringListType),
                    "The list of currently selected values. This should be bound to a string array in the data model.",
                    required = true,
                ),
                Property(
                    "displayStyle",
                    EnumOf(listOf("checkbox", "chips")),
                    "The display style of the component.",
                    default = JsonPrimitive("checkbox"),
                ),
                Property(
                    "filterable",
                    Primitive("boolean"),
                    "If true, displays a search input to filter the options.",
                    default = JsonPrimitive(false),
                ),
                weightProperty,
            ),
        ),
        ComponentDecl(
            "Slider",
            listOf(
                checksProperty,
                Property("label", Ref(dynamicStringType), "The label for the slider."),
                Property(
                    "min",
                    Primitive("number"),
                    "The minimum value of the slider.",
                    default = JsonPrimitive(0),
                ),
                Property(
                    "max",
                    Primitive("number"),
                    "The maximum value of the slider.",
                    required = true,
                ),
                Property(
                    "value",
                    Ref(dynamicNumberType),
                    "The current value of the slider.",
                    required = true,
                ),
                Property(
                    "steps",
                    Primitive("integer", minimum = 1),
                    "The number of discrete divisions in the slider range. If specified, the slider will snap to discrete values.",
                ),
                weightProperty,
            ),
        ),
        ComponentDecl(
            "DateTimeInput",
            listOf(
                checksProperty,
                Property(
                    "value",
                    Ref(dynamicStringType),
                    "The selected date and/or time value in ISO 8601 format. If not yet set, initialize with an empty string.",
                    required = true,
                ),
                Property(
                    "enableDate",
                    Primitive("boolean"),
                    "If true, allows the user to select a date.",
                    default = JsonPrimitive(false),
                ),
                Property(
                    "enableTime",
                    Primitive("boolean"),
                    "If true, allows the user to select a time.",
                    default = JsonPrimitive(false),
                ),
                Property(
                    "min",
                    isoDateTimeString,
                    "The minimum allowed date/time in ISO 8601 format.",
                ),
                Property(
                    "max",
                    isoDateTimeString,
                    "The maximum allowed date/time in ISO 8601 format.",
                ),
                Property("label", Ref(dynamicStringType), "The text label for the input field."),
                weightProperty,
            ),
        ),
    )
