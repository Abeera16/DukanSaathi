package com.dukansaathi.app.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * DukanSaathi line icon set — the exact 24dp, 1.75-stroke icons from the approved mockups.
 * Paths are generated from the design system's SVG sources; tint them with Icon(tint = ...).
 */
object DsIcons {
    private class P(val d: String, val filled: Boolean = false, val stroke: Float = 1.75f)

    private fun icon(name: String, vararg paths: P): ImageVector {
        val b = ImageVector.Builder(
            name = name, defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f
        )
        paths.forEach { p ->
            b.addPath(
                pathData = addPathNodes(p.d),
                fill = if (p.filled) SolidColor(Color.Black) else null,
                stroke = if (p.filled) null else SolidColor(Color.Black),
                strokeLineWidth = p.stroke,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }
        return b.build()
    }

    val Mic: ImageVector by lazy { icon("Mic",
        P("M12.0,2.5h0.0a3.0,3.0 0 0 1 3.0,3.0v5.5a3.0,3.0 0 0 1 -3.0,3.0h-0.0a3.0,3.0 0 0 1 -3.0,-3.0v-5.5a3.0,3.0 0 0 1 3.0,-3.0z", filled = false, stroke = 1.75f),
        P("M5.5 10.5a6.5 6.5 0 0 0 13 0M12 17v4M8.5 21h7", filled = false, stroke = 1.75f)
    ) }
    val Home: ImageVector by lazy { icon("Home",
        P("M3.5 10.5 12 3.5l8.5 7V20a1 1 0 0 1-1 1H15v-6H9v6H4.5a1 1 0 0 1-1-1z", filled = false, stroke = 1.75f)
    ) }
    val Book: ImageVector by lazy { icon("Book",
        P("M5 4.5A1.5 1.5 0 0 1 6.5 3H19v15H6.5A1.5 1.5 0 0 0 5 19.5zM5 19.5A1.5 1.5 0 0 0 6.5 21H19M9 7.5h6M9 11h4", filled = false, stroke = 1.75f)
    ) }
    val Box: ImageVector by lazy { icon("Box",
        P("M20.5 7.5 12 3 3.5 7.5v9L12 21l8.5-4.5zM3.5 7.5 12 12l8.5-4.5M12 12v9", filled = false, stroke = 1.75f)
    ) }
    val Chart: ImageVector by lazy { icon("Chart",
        P("M5 20v-8M10.5 20V5M16 20v-5.5M21 20H3", filled = false, stroke = 1.75f)
    ) }
    val Back: ImageVector by lazy { icon("Back",
        P("M19 12H5M11 18l-6-6 6-6", filled = false, stroke = 1.75f)
    ) }
    val Search: ImageVector by lazy { icon("Search",
        P("M4.5,11.0a6.5,6.5 0 1,0 13.0,0a6.5,6.5 0 1,0 -13.0,0z", filled = false, stroke = 1.75f),
        P("m20 20-4-4", filled = false, stroke = 1.75f)
    ) }
    val Bell: ImageVector by lazy { icon("Bell",
        P("M6 9.5a6 6 0 0 1 12 0c0 5.5 2.5 7 2.5 7h-17S6 15 6 9.5M10 20a2 2 0 0 0 4 0", filled = false, stroke = 1.75f)
    ) }
    val Gear: ImageVector by lazy { icon("Gear",
        P("M9.0,12.0a3.0,3.0 0 1,0 6.0,0a3.0,3.0 0 1,0 -6.0,0z", filled = false, stroke = 1.75f),
        P("M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z", filled = false, stroke = 1.75f)
    ) }
    val More: ImageVector by lazy { icon("More",
        P("M10.8,5.5a1.2,1.2 0 1,0 2.4,0a1.2,1.2 0 1,0 -2.4,0z", filled = true, stroke = 1.75f),
        P("M10.8,12.0a1.2,1.2 0 1,0 2.4,0a1.2,1.2 0 1,0 -2.4,0z", filled = true, stroke = 1.75f),
        P("M10.8,18.5a1.2,1.2 0 1,0 2.4,0a1.2,1.2 0 1,0 -2.4,0z", filled = true, stroke = 1.75f)
    ) }
    val Check: ImageVector by lazy { icon("Check",
        P("M20 6.5 9 17.5l-5-5", filled = false, stroke = 1.75f)
    ) }
    val Close: ImageVector by lazy { icon("Close",
        P("M18 6 6 18M6 6l12 12", filled = false, stroke = 1.75f)
    ) }
    val Plus: ImageVector by lazy { icon("Plus",
        P("M12 5v14M5 12h14", filled = false, stroke = 1.75f)
    ) }
    val Minus: ImageVector by lazy { icon("Minus",
        P("M5 12h14", filled = false, stroke = 1.75f)
    ) }
    val Pencil: ImageVector by lazy { icon("Pencil",
        P("M4 20h4L19 9a2.8 2.8 0 0 0-4-4L4 16zM13.5 6.5l4 4", filled = false, stroke = 1.75f)
    ) }
    val Keyboard: ImageVector by lazy { icon("Keyboard",
        P("M4.5,6.0h15.0a2.0,2.0 0 0 1 2.0,2.0v8.0a2.0,2.0 0 0 1 -2.0,2.0h-15.0a2.0,2.0 0 0 1 -2.0,-2.0v-8.0a2.0,2.0 0 0 1 2.0,-2.0z", filled = false, stroke = 1.75f),
        P("M6.5 10h.01M10 10h.01M14 10h.01M17.5 10h.01M7.5 14h9", filled = false, stroke = 1.75f)
    ) }
    val Chat: ImageVector by lazy { icon("Chat",
        P("M20.5 12a8.5 8.5 0 0 1-12.5 7.5L3.5 20.5l1.1-4.3A8.5 8.5 0 1 1 20.5 12z", filled = false, stroke = 1.75f),
        P("M8.5 10.5h7M8.5 13.5h4.5", filled = false, stroke = 1.75f)
    ) }
    val Cloudoff: ImageVector by lazy { icon("Cloudoff",
        P("M3 3l18 18M9.2 5.4A6 6 0 0 1 17.7 9H18a4 4 0 0 1 2.4 7.2M16 19H7a5 5 0 0 1-2.4-9.4", filled = false, stroke = 1.75f)
    ) }
    val Cloudok: ImageVector by lazy { icon("Cloudok",
        P("M7 19a5 5 0 0 1-.6-10A6 6 0 0 1 17.7 9H18a4 4 0 0 1 0 10z", filled = false, stroke = 1.75f),
        P("m9.5 14 2 2 3.5-3.5", filled = false, stroke = 1.75f)
    ) }
    val Refresh: ImageVector by lazy { icon("Refresh",
        P("M20 11a8 8 0 0 0-14.6-4.5M4.5 3.5v4h4M4 13a8 8 0 0 0 14.6 4.5M19.5 20.5v-4h-4", filled = false, stroke = 1.75f)
    ) }
    val Alert: ImageVector by lazy { icon("Alert",
        P("M10.3 4 2.6 17.5A2 2 0 0 0 4.3 20.5h15.4a2 2 0 0 0 1.7-3L13.7 4a2 2 0 0 0-3.4 0zM12 9.5v4M12 17h.01", filled = false, stroke = 1.75f)
    ) }
    val Clock: ImageVector by lazy { icon("Clock",
        P("M3.5,12.0a8.5,8.5 0 1,0 17.0,0a8.5,8.5 0 1,0 -17.0,0z", filled = false, stroke = 1.75f),
        P("M12 7.5V12l3 2", filled = false, stroke = 1.75f)
    ) }
    val Calendar: ImageVector by lazy { icon("Calendar",
        P("M5.5,5.0h13.0a2.0,2.0 0 0 1 2.0,2.0v11.5a2.0,2.0 0 0 1 -2.0,2.0h-13.0a2.0,2.0 0 0 1 -2.0,-2.0v-11.5a2.0,2.0 0 0 1 2.0,-2.0z", filled = false, stroke = 1.75f),
        P("M3.5 10h17M8 3v4M16 3v4", filled = false, stroke = 1.75f)
    ) }
    val Phone: ImageVector by lazy { icon("Phone",
        P("M5.5 4h3.5l1.8 4.5-2.3 1.4a10.5 10.5 0 0 0 5.6 5.6l1.4-2.3L20 15v3.5a2 2 0 0 1-2.2 2A15.5 15.5 0 0 1 3.5 6.2 2 2 0 0 1 5.5 4z", filled = false, stroke = 1.75f)
    ) }
    val User: ImageVector by lazy { icon("User",
        P("M8.0,8.0a4.0,4.0 0 1,0 8.0,0a4.0,4.0 0 1,0 -8.0,0z", filled = false, stroke = 1.75f),
        P("M4.5 20.5a7.5 7.5 0 0 1 15 0", filled = false, stroke = 1.75f)
    ) }
    val ChevronRight: ImageVector by lazy { icon("ChevronRight",
        P("m9.5 6 6 6-6 6", filled = false, stroke = 1.75f)
    ) }
    val ChevronDown: ImageVector by lazy { icon("ChevronDown",
        P("m6 9.5 6 6 6-6", filled = false, stroke = 1.75f)
    ) }
    val ChevronUp: ImageVector by lazy { icon("ChevronUp",
        P("m6 14.5 6-6 6 6", filled = false, stroke = 1.75f)
    ) }
    val Play: ImageVector by lazy { icon("Play",
        P("M8 5v14l11-7z", filled = true, stroke = 1.75f)
    ) }
    val Pause: ImageVector by lazy { icon("Pause",
        P("M8.5 5v14M15.5 5v14", filled = false, stroke = 3.0f)
    ) }
    val Help: ImageVector by lazy { icon("Help",
        P("M3.5,12.0a8.5,8.5 0 1,0 17.0,0a8.5,8.5 0 1,0 -17.0,0z", filled = false, stroke = 1.75f),
        P("M9.6 9.3a2.5 2.5 0 1 1 3.4 2.3c-.6.3-1 .8-1 1.5v.4M12 16.8h.01", filled = false, stroke = 1.75f)
    ) }
    val Sort: ImageVector by lazy { icon("Sort",
        P("M7 4v16M3.5 16.5 7 20l3.5-3.5M17 20V4M13.5 7.5 17 4l3.5 3.5", filled = false, stroke = 1.75f)
    ) }
    val Cart: ImageVector by lazy { icon("Cart",
        P("M7.6,20.0a1.4,1.4 0 1,0 2.8,0a1.4,1.4 0 1,0 -2.8,0z", filled = false, stroke = 1.75f),
        P("M16.6,20.0a1.4,1.4 0 1,0 2.8,0a1.4,1.4 0 1,0 -2.8,0z", filled = false, stroke = 1.75f),
        P("M2.5 3.5h2.8l2.5 11.6a2 2 0 0 0 2 1.6h7.4a2 2 0 0 0 1.9-1.5L21 8H6.2", filled = false, stroke = 1.75f)
    ) }
    val Cash: ImageVector by lazy { icon("Cash",
        P("M4.5,6.0h15.0a2.0,2.0 0 0 1 2.0,2.0v8.0a2.0,2.0 0 0 1 -2.0,2.0h-15.0a2.0,2.0 0 0 1 -2.0,-2.0v-8.0a2.0,2.0 0 0 1 2.0,-2.0z", filled = false, stroke = 1.75f),
        P("M9.4,12.0a2.6,2.6 0 1,0 5.2,0a2.6,2.6 0 1,0 -5.2,0z", filled = false, stroke = 1.75f),
        P("M6 12h.01M18 12h.01", filled = false, stroke = 1.75f)
    ) }
    val Receipt: ImageVector by lazy { icon("Receipt",
        P("M5.5 3h13v18l-2.6-1.6L13.3 21l-2.6-1.6L8.1 21l-2.6-1.6zM9 8h6M9 11.5h6M9 15h3.5", filled = false, stroke = 1.75f)
    ) }
    val Credit: ImageVector by lazy { icon("Credit",
        P("M5.7,8.0a3.8,3.8 0 1,0 7.6,0a3.8,3.8 0 1,0 -7.6,0z", filled = false, stroke = 1.75f),
        P("M2.5 20.5a7 7 0 0 1 10-6.3", filled = false, stroke = 1.75f),
        P("M13.5,16.5a4.0,4.0 0 1,0 8.0,0a4.0,4.0 0 1,0 -8.0,0z", filled = false, stroke = 1.75f),
        P("M17.5 14.5v2.2l1.4.9", filled = false, stroke = 1.75f)
    ) }
    val Lost: ImageVector by lazy { icon("Lost",
        P("M4.5,11.0a6.5,6.5 0 1,0 13.0,0a6.5,6.5 0 1,0 -13.0,0z", filled = false, stroke = 1.75f),
        P("m20 20-4-4M8.8 8.8l4.4 4.4M13.2 8.8l-4.4 4.4", filled = false, stroke = 1.75f)
    ) }
    val Truck: ImageVector by lazy { icon("Truck",
        P("M3.5,6.0h9.5a1.0,1.0 0 0 1 1.0,1.0v8.0a1.0,1.0 0 0 1 -1.0,1.0h-9.5a1.0,1.0 0 0 1 -1.0,-1.0v-8.0a1.0,1.0 0 0 1 1.0,-1.0z", filled = false, stroke = 1.75f),
        P("M14 9.5h3.8l3 3V16H14", filled = false, stroke = 1.75f),
        P("M4.7,18.0a1.8,1.8 0 1,0 3.6,0a1.8,1.8 0 1,0 -3.6,0z", filled = false, stroke = 1.75f),
        P("M15.7,18.0a1.8,1.8 0 1,0 3.6,0a1.8,1.8 0 1,0 -3.6,0z", filled = false, stroke = 1.75f)
    ) }
    val Store: ImageVector by lazy { icon("Store",
        P("M3.5 9 5 4h14l1.5 5M4.5 9v11h15V9M3.5 9h17M9.5 20v-5.5h5V20", filled = false, stroke = 1.75f)
    ) }
    val Globe: ImageVector by lazy { icon("Globe",
        P("M3.5,12.0a8.5,8.5 0 1,0 17.0,0a8.5,8.5 0 1,0 -17.0,0z", filled = false, stroke = 1.75f),
        P("M3.5 12h17M12 3.5a13 13 0 0 1 0 17M12 3.5a13 13 0 0 0 0 17", filled = false, stroke = 1.75f)
    ) }
    val Shield: ImageVector by lazy { icon("Shield",
        P("M12 3 4.5 6v5.5c0 4.8 3.2 8 7.5 9.5 4.3-1.5 7.5-4.7 7.5-9.5V6z", filled = false, stroke = 1.75f),
        P("m9 12 2 2 4-4", filled = false, stroke = 1.75f)
    ) }
    val Lock: ImageVector by lazy { icon("Lock",
        P("M7.0,10.5h10.0a2.0,2.0 0 0 1 2.0,2.0v6.0a2.0,2.0 0 0 1 -2.0,2.0h-10.0a2.0,2.0 0 0 1 -2.0,-2.0v-6.0a2.0,2.0 0 0 1 2.0,-2.0z", filled = false, stroke = 1.75f),
        P("M8.5 10.5V7.5a3.5 3.5 0 0 1 7 0v3", filled = false, stroke = 1.75f)
    ) }
    val Bulb: ImageVector by lazy { icon("Bulb",
        P("M9.5 18h5M10.5 21h3M12 3a6 6 0 0 0-3.6 10.8c.6.5 1.1 1.2 1.1 2v.2h5v-.2c0-.8.5-1.5 1.1-2A6 6 0 0 0 12 3z", filled = false, stroke = 1.75f)
    ) }
    val ExternalLink: ImageVector by lazy { icon("ExternalLink",
        P("M14 4h6v6M20 4l-9 9M18 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5", filled = false, stroke = 1.75f)
    ) }
    val Stop: ImageVector by lazy { icon("Stop",
        P("M9.0,7.0h6.0a2.0,2.0 0 0 1 2.0,2.0v6.0a2.0,2.0 0 0 1 -2.0,2.0h-6.0a2.0,2.0 0 0 1 -2.0,-2.0v-6.0a2.0,2.0 0 0 1 2.0,-2.0z", filled = true, stroke = 1.75f)
    ) }
    val Down: ImageVector by lazy { icon("Down",
        P("m3 7 7 7 4-4 7 7M21 11.5V17h-5.5", filled = false, stroke = 1.75f)
    ) }
    val Up: ImageVector by lazy { icon("Up",
        P("m3 17 7-7 4 4 7-7M21 12.5V7h-5.5", filled = false, stroke = 1.75f)
    ) }
    val Vol: ImageVector by lazy { icon("Vol",
        P("M4 9.5v5h3.5L12 18.5v-13L7.5 9.5zM15.5 9a4.5 4.5 0 0 1 0 6M18 6.5a8 8 0 0 1 0 11", filled = false, stroke = 1.75f)
    ) }
    val Filter: ImageVector by lazy { icon("Filter",
        P("M4 5.5h16M7 12h10M10 18.5h4", filled = false, stroke = 1.75f)
    ) }
    val Wifioff: ImageVector by lazy { icon("Wifioff",
        P("M3 3l18 18M8.6 16.2a5 5 0 0 1 6.8 0M5 12.6a10 10 0 0 1 4.3-2.4M19 12.6a10 10 0 0 0-2.2-1.6M2 8.6a15 15 0 0 1 4-2.4M22 8.6A15 15 0 0 0 10.8 5M12 19.5h.01", filled = false, stroke = 1.75f)
    ) }
    val Backspace: ImageVector by lazy { icon("Backspace",
        P("M21 5.5H8.5L3 12l5.5 6.5H21zM12 9.5l5 5M17 9.5l-5 5", filled = false, stroke = 1.75f)
    ) }
    val Trash: ImageVector by lazy { icon("Trash",
        P("M4.5 7h15M10 11v6M14 11v6M6.5 7l.9 13h9.2l.9-13M9.5 7V4h5v3", filled = false, stroke = 1.75f)
    ) }
    val List: ImageVector by lazy { icon("List",
        P("M7.0,4.0h10.0a2.0,2.0 0 0 1 2.0,2.0v13.0a2.0,2.0 0 0 1 -2.0,2.0h-10.0a2.0,2.0 0 0 1 -2.0,-2.0v-13.0a2.0,2.0 0 0 1 2.0,-2.0z", filled = false, stroke = 1.75f),
        P("M9 4V3h6v1M9 10h6M9 14h6M9 18h3", filled = false, stroke = 1.75f)
    ) }
    val Sync: ImageVector by lazy { icon("Sync",
        P("M20 12a8 8 0 0 1-13.7 5.6M4 12a8 8 0 0 1 13.7-5.6M17.5 3v3.6h-3.6M6.5 21v-3.6h3.6", filled = false, stroke = 1.75f)
    ) }
    val Pin: ImageVector by lazy { icon("Pin",
        P("M12 21s-6.5-5.5-6.5-11a6.5 6.5 0 0 1 13 0c0 5.5-6.5 11-6.5 11z", filled = false, stroke = 1.75f),
        P("M9.7,10.0a2.3,2.3 0 1,0 4.6,0a2.3,2.3 0 1,0 -4.6,0z", filled = false, stroke = 1.75f)
    ) }
    val Tag: ImageVector by lazy { icon("Tag",
        P("M3.5 12V4.5a1 1 0 0 1 1-1H12l8.5 8.5-8.5 8.5z", filled = false, stroke = 1.75f),
        P("M6.6,8.0a1.4,1.4 0 1,0 2.8,0a1.4,1.4 0 1,0 -2.8,0z", filled = false, stroke = 1.75f)
    ) }
    val Eye: ImageVector by lazy { icon("Eye",
        P("M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12z", filled = false, stroke = 1.75f),
        P("M9.2,12.0a2.8,2.8 0 1,0 5.6,0a2.8,2.8 0 1,0 -5.6,0z", filled = false, stroke = 1.75f)
    ) }
    val Data: ImageVector by lazy { icon("Data",
        P("M4.5,6.0a7.5,2.8 0 1,0 15.0,0a7.5,2.8 0 1,0 -15.0,0z", filled = false, stroke = 1.75f),
        P("M4.5 6v12c0 1.5 3.4 2.8 7.5 2.8s7.5-1.3 7.5-2.8V6M4.5 12c0 1.5 3.4 2.8 7.5 2.8s7.5-1.3 7.5-2.8", filled = false, stroke = 1.75f)
    ) }
    val Download: ImageVector by lazy { icon("Download",
        P("M12 4v11M7.5 10.5 12 15l4.5-4.5M4.5 20h15", filled = false, stroke = 1.75f)
    ) }
    val Logout: ImageVector by lazy { icon("Logout",
        P("M14.5 4H19a1 1 0 0 1 1 1v14a1 1 0 0 1-1 1h-4.5M10 16.5 14.5 12 10 7.5M14.5 12H4", filled = false, stroke = 1.75f)
    ) }
    val Speed: ImageVector by lazy { icon("Speed",
        P("M4 17a8 8 0 1 1 16 0M12 17l4-5", filled = false, stroke = 1.75f)
    ) }
    val Send: ImageVector by lazy { icon("Send",
        P("m4 12 16-8-5.5 16-3-6.5z", filled = false, stroke = 1.75f),
        P("m11.5 13.5 3-3", filled = false, stroke = 1.75f)
    ) }
}
