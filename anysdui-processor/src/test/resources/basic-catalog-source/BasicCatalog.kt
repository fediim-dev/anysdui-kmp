// Test fixture for BasicCatalogEquivalenceTest: the 18 upstream basic-catalog components as stubs.
// No package or import lines: the test prepends them. @SduiSchema strings are upstream's property
// schemas (contract/a2ui/basic_catalog.json) without descriptions.

@SduiCatalog(catalogId = "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json")
object BasicCatalog

enum class TextVariant { Caption, Body }
enum class ImageFit { Contain, Cover, Fill, None, ScaleDown }
enum class ImageVariant { Icon, Avatar, SmallFeature, MediumFeature, LargeFeature, Header }
enum class RowJustify { Center, End, SpaceAround, SpaceBetween, SpaceEvenly, Start, Stretch }
enum class ColumnJustify { Start, Center, End, SpaceBetween, SpaceAround, SpaceEvenly, Stretch }
enum class CrossAlign { Start, Center, End, Stretch }
enum class ColumnAlign { Center, End, Start, Stretch }
enum class ListDirection { Vertical, Horizontal }
enum class DividerAxis { Horizontal, Vertical }
enum class ButtonVariant { Default, Primary, Borderless }
enum class TextFieldVariant { LongText, Number, ShortText, Obscured }
enum class ChoiceVariant { MultipleSelection, MutuallyExclusive }
enum class ChoiceDisplayStyle { Checkbox, Chips }

@SduiComponent @Composable
fun Text(text: String, @SduiDefault("TextVariant.Body") variant: TextVariant = TextVariant.Body) {}

@SduiComponent @Composable
fun Image(
    url: String,
    @SduiDefault("null") description: String? = null,
    @SduiDefault("ImageFit.Fill") fit: ImageFit = ImageFit.Fill,
    @SduiDefault("ImageVariant.MediumFeature") variant: ImageVariant = ImageVariant.MediumFeature
) {}

@SduiComponent @Composable
fun Icon(
    @SduiSchema("""{"oneOf":[{"type":"string","enum":["accountCircle","add","arrowBack","arrowForward","attachFile","calendarToday","call","camera","check","close","delete","download","edit","event","error","fastForward","favorite","favoriteOff","folder","help","home","info","locationOn","lock","lockOpen","mail","menu","moreVert","moreHoriz","notificationsOff","notifications","pause","payment","person","phone","photo","play","print","refresh","rewind","search","send","settings","share","shoppingCart","skipNext","skipPrevious","star","starHalf","starOff","stop","upload","visibility","visibilityOff","volumeDown","volumeMute","volumeOff","volumeUp","warning"]},{"type":"object","properties":{"svgPath":{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString"}},"required":["svgPath"],"additionalProperties":false},{"${'$'}ref":"common_types.json#/${'$'}defs/DataBinding"}]}""")
    name: JsonElement?
) {}

@SduiComponent @Composable
fun Video(url: String, @SduiDefault("null") posterUrl: String? = null) {}

@SduiComponent @Composable
fun AudioPlayer(url: String, @SduiDefault("null") description: String? = null) {}

@SduiComponent @Composable
fun Row(
    children: @Composable () -> Unit,
    @SduiDefault("RowJustify.Start") justify: RowJustify = RowJustify.Start,
    @SduiDefault("CrossAlign.Stretch") align: CrossAlign = CrossAlign.Stretch
) {}

@SduiComponent @Composable
fun Column(
    children: @Composable () -> Unit,
    @SduiDefault("ColumnJustify.Start") justify: ColumnJustify = ColumnJustify.Start,
    @SduiDefault("ColumnAlign.Stretch") align: ColumnAlign = ColumnAlign.Stretch
) {}

@SduiComponent @Composable
fun List(
    children: @Composable () -> Unit,
    @SduiDefault("ListDirection.Vertical") direction: ListDirection = ListDirection.Vertical,
    @SduiDefault("CrossAlign.Stretch") align: CrossAlign = CrossAlign.Stretch
) {}

@SduiComponent @Composable
fun Card(@SduiChild child: @Composable () -> Unit) {}

@SduiComponent @Composable
fun Tabs(
    @SduiSchema("""{"type":"array","minItems":1,"items":{"type":"object","properties":{"title":{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString"},"child":{"${'$'}ref":"common_types.json#/${'$'}defs/Child"}},"required":["title","child"],"additionalProperties":false}}""")
    tabs: JsonArray
) {}

@SduiComponent @Composable
fun Modal(@SduiChild trigger: @Composable () -> Unit, @SduiChild content: @Composable () -> Unit) {}

@SduiComponent @Composable
fun Divider(@SduiDefault("DividerAxis.Horizontal") axis: DividerAxis = DividerAxis.Horizontal) {}

@SduiComponent @SduiCheckable @Composable
fun Button(
    @SduiChild child: @Composable () -> Unit,
    action: () -> Unit,
    @SduiDefault("ButtonVariant.Default") variant: ButtonVariant = ButtonVariant.Default
) {}

@SduiComponent @SduiCheckable @Composable
fun TextField(
    label: String,
    value: String,
    @SduiDefault("null") placeholder: String? = null,
    @SduiDefault("TextFieldVariant.ShortText") variant: TextFieldVariant = TextFieldVariant.ShortText
) {}

@SduiComponent @SduiCheckable @Composable
fun CheckBox(label: String, value: Boolean) {}

@SduiComponent @SduiCheckable @Composable
fun ChoicePicker(
    @SduiSchema("""{"type":"array","items":{"type":"object","properties":{"label":{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString"},"value":{"type":"string"}},"required":["label","value"],"additionalProperties":false}}""")
    options: JsonArray,
    @SduiSchema("""{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicStringList"}""")
    value: JsonElement?,
    @SduiDefault("null") label: String? = null,
    @SduiDefault("ChoiceVariant.MutuallyExclusive") variant: ChoiceVariant = ChoiceVariant.MutuallyExclusive,
    @SduiDefault("ChoiceDisplayStyle.Checkbox") displayStyle: ChoiceDisplayStyle = ChoiceDisplayStyle.Checkbox,
    @SduiSchema("""{"type":"boolean","default":false}""")
    @SduiDefault("false") filterable: Boolean = false
) {}

@SduiComponent @SduiCheckable @Composable
fun Slider(
    value: Float,
    @SduiSchema("""{"type":"number"}""")
    max: Float,
    @SduiDefault("null") label: String? = null,
    @SduiSchema("""{"type":"number","default":0}""")
    @SduiDefault("0f") min: Float = 0f,
    @SduiSchema("""{"type":"integer","minimum":1}""")
    @SduiDefault("null") steps: Int? = null
) {}

@SduiComponent @SduiCheckable @Composable
fun DateTimeInput(
    value: String,
    @SduiSchema("""{"type":"boolean","default":false}""")
    @SduiDefault("false") enableDate: Boolean = false,
    @SduiSchema("""{"type":"boolean","default":false}""")
    @SduiDefault("false") enableTime: Boolean = false,
    @SduiSchema("""{"allOf":[{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString"},{"if":{"type":"string"},"then":{"oneOf":[{"format":"date"},{"format":"time"},{"format":"date-time"}]}}]}""")
    @SduiDefault("null") min: String? = null,
    @SduiSchema("""{"allOf":[{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString"},{"if":{"type":"string"},"then":{"oneOf":[{"format":"date"},{"format":"time"},{"format":"date-time"}]}}]}""")
    @SduiDefault("null") max: String? = null,
    @SduiDefault("null") label: String? = null
) {}
