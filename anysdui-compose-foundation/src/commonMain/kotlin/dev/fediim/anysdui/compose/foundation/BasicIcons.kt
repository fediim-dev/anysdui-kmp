package dev.fediim.anysdui.compose.foundation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.StarHalf
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeMute
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.PathParser

/** The 59 icon names of upstream's `Icon.name` enum, in upstream's order. */
internal val BASIC_ICON_NAMES: List<String> =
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

/**
 * The Material vector for a basic-catalog icon name; null for a name outside [BASIC_ICON_NAMES].
 */
internal fun basicIcon(name: String): ImageVector? =
    when (name) {
        "accountCircle" -> Icons.Filled.AccountCircle
        "add" -> Icons.Filled.Add
        "arrowBack" -> Icons.AutoMirrored.Filled.ArrowBack
        "arrowForward" -> Icons.AutoMirrored.Filled.ArrowForward
        "attachFile" -> Icons.Filled.AttachFile
        "calendarToday" -> Icons.Filled.CalendarToday
        "call" -> Icons.Filled.Call
        "camera" -> Icons.Filled.Camera
        "check" -> Icons.Filled.Check
        "close" -> Icons.Filled.Close
        "delete" -> Icons.Filled.Delete
        "download" -> Icons.Filled.Download
        "edit" -> Icons.Filled.Edit
        "event" -> Icons.Filled.Event
        "error" -> Icons.Filled.Error
        "fastForward" -> Icons.Filled.FastForward
        "favorite" -> Icons.Filled.Favorite
        "favoriteOff" -> Icons.Filled.FavoriteBorder
        "folder" -> Icons.Filled.Folder
        "help" -> Icons.AutoMirrored.Filled.Help
        "home" -> Icons.Filled.Home
        "info" -> Icons.Filled.Info
        "locationOn" -> Icons.Filled.LocationOn
        "lock" -> Icons.Filled.Lock
        "lockOpen" -> Icons.Filled.LockOpen
        "mail" -> Icons.Filled.Mail
        "menu" -> Icons.Filled.Menu
        "moreVert" -> Icons.Filled.MoreVert
        "moreHoriz" -> Icons.Filled.MoreHoriz
        "notificationsOff" -> Icons.Filled.NotificationsOff
        "notifications" -> Icons.Filled.Notifications
        "pause" -> Icons.Filled.Pause
        "payment" -> Icons.Filled.Payment
        "person" -> Icons.Filled.Person
        "phone" -> Icons.Filled.Phone
        "photo" -> Icons.Filled.Photo
        "play" -> Icons.Filled.PlayArrow
        "print" -> Icons.Filled.Print
        "refresh" -> Icons.Filled.Refresh
        "rewind" -> Icons.Filled.FastRewind
        "search" -> Icons.Filled.Search
        "send" -> Icons.AutoMirrored.Filled.Send
        "settings" -> Icons.Filled.Settings
        "share" -> Icons.Filled.Share
        "shoppingCart" -> Icons.Filled.ShoppingCart
        "skipNext" -> Icons.Filled.SkipNext
        "skipPrevious" -> Icons.Filled.SkipPrevious
        "star" -> Icons.Filled.Star
        "starHalf" -> Icons.AutoMirrored.Filled.StarHalf
        "starOff" -> Icons.Filled.StarBorder
        "stop" -> Icons.Filled.Stop
        "upload" -> Icons.Filled.Upload
        "visibility" -> Icons.Filled.Visibility
        "visibilityOff" -> Icons.Filled.VisibilityOff
        "volumeDown" -> Icons.AutoMirrored.Filled.VolumeDown
        "volumeMute" -> Icons.AutoMirrored.Filled.VolumeMute
        "volumeOff" -> Icons.AutoMirrored.Filled.VolumeOff
        "volumeUp" -> Icons.AutoMirrored.Filled.VolumeUp
        "warning" -> Icons.Filled.Warning
        else -> null
    }

internal const val MAX_SVG_PATH_CHARS = 4096
internal const val MAX_SVG_PATH_COMMANDS = 512
private const val MAX_COORDINATE = 1024f

/**
 * Parses untrusted SVG path data for a 24×24 icon (RFC-0004 A.7.3); null when it must not be drawn.
 *
 * [Invariant] Rejects more than 4 096 characters before parsing, more than 512 commands (each
 * implicitly repeated coordinate set counts as one), any non-finite number, and anything the parser
 * refuses. [Invariant] Coordinates and arc radii are clamped to ±1 024; arc rotation and flags are
 * kept.
 */
internal fun parseSvgPath(data: String): List<PathNode>? {
    if (data.length > MAX_SVG_PATH_CHARS) return null
    val nodes =
        try {
            PathParser().parsePathString(data).toNodes()
        } catch (_: Exception) {
            return null
        }
    if (nodes.isEmpty() || nodes.size > MAX_SVG_PATH_COMMANDS) return null
    var finite = true
    fun c(value: Float): Float {
        if (!value.isFinite()) finite = false
        return value.coerceIn(-MAX_COORDINATE, MAX_COORDINATE)
    }
    val clamped = nodes.map { node ->
        when (node) {
            is PathNode.Close -> node
            is PathNode.MoveTo -> PathNode.MoveTo(c(node.x), c(node.y))
            is PathNode.RelativeMoveTo -> PathNode.RelativeMoveTo(c(node.dx), c(node.dy))
            is PathNode.LineTo -> PathNode.LineTo(c(node.x), c(node.y))
            is PathNode.RelativeLineTo -> PathNode.RelativeLineTo(c(node.dx), c(node.dy))
            is PathNode.HorizontalTo -> PathNode.HorizontalTo(c(node.x))
            is PathNode.RelativeHorizontalTo -> PathNode.RelativeHorizontalTo(c(node.dx))
            is PathNode.VerticalTo -> PathNode.VerticalTo(c(node.y))
            is PathNode.RelativeVerticalTo -> PathNode.RelativeVerticalTo(c(node.dy))
            is PathNode.CurveTo ->
                PathNode.CurveTo(
                    c(node.x1),
                    c(node.y1),
                    c(node.x2),
                    c(node.y2),
                    c(node.x3),
                    c(node.y3),
                )
            is PathNode.RelativeCurveTo ->
                PathNode.RelativeCurveTo(
                    c(node.dx1),
                    c(node.dy1),
                    c(node.dx2),
                    c(node.dy2),
                    c(node.dx3),
                    c(node.dy3),
                )
            is PathNode.ReflectiveCurveTo ->
                PathNode.ReflectiveCurveTo(c(node.x1), c(node.y1), c(node.x2), c(node.y2))
            is PathNode.RelativeReflectiveCurveTo ->
                PathNode.RelativeReflectiveCurveTo(
                    c(node.dx1),
                    c(node.dy1),
                    c(node.dx2),
                    c(node.dy2),
                )
            is PathNode.QuadTo -> PathNode.QuadTo(c(node.x1), c(node.y1), c(node.x2), c(node.y2))
            is PathNode.RelativeQuadTo ->
                PathNode.RelativeQuadTo(c(node.dx1), c(node.dy1), c(node.dx2), c(node.dy2))
            is PathNode.ReflectiveQuadTo -> PathNode.ReflectiveQuadTo(c(node.x), c(node.y))
            is PathNode.RelativeReflectiveQuadTo ->
                PathNode.RelativeReflectiveQuadTo(c(node.dx), c(node.dy))
            is PathNode.ArcTo -> {
                if (!node.theta.isFinite()) finite = false
                PathNode.ArcTo(
                    c(node.horizontalEllipseRadius),
                    c(node.verticalEllipseRadius),
                    node.theta,
                    node.isMoreThanHalf,
                    node.isPositiveArc,
                    c(node.arcStartX),
                    c(node.arcStartY),
                )
            }
            is PathNode.RelativeArcTo -> {
                if (!node.theta.isFinite()) finite = false
                PathNode.RelativeArcTo(
                    c(node.horizontalEllipseRadius),
                    c(node.verticalEllipseRadius),
                    node.theta,
                    node.isMoreThanHalf,
                    node.isPositiveArc,
                    c(node.arcStartDx),
                    c(node.arcStartDy),
                )
            }
        }
    }
    return clamped.takeIf { finite }
}
