package smoke

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.SingleChoiceSegmentedButtonRowScope
import androidx.compose.runtime.Composer
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import dev.fediim.anysdui.annotations.SduiAlignment
import kotlinx.coroutines.flow.Flow

// This compilation depends on dev.fediim:anysdui-compose-material3 and nothing else (#1736, C7):
// each alias names a type a published signature exposes, so it compiles only if the catalog's
// api dependencies carry that type's artifact. Flow arrives through anysdui-runtime.
internal typealias CatalogComposer = Composer

internal typealias CatalogModifier = Modifier

internal typealias CatalogColor = Color

internal typealias CatalogTextStyle = TextStyle

internal typealias CatalogDp = Dp

internal typealias CatalogShape = Shape

internal typealias CatalogBoxScope = BoxScope

internal typealias CatalogCornerBasedShape = CornerBasedShape

internal typealias CatalogSegmentedRowScope = SingleChoiceSegmentedButtonRowScope

internal typealias CatalogAlignment = SduiAlignment

internal typealias CatalogFlow<T> = Flow<T>
