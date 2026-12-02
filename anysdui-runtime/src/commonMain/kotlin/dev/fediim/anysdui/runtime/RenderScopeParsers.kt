package dev.fediim.anysdui.runtime

import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration

internal fun parseFontFamily(family: String): FontFamily =
    when (family.lowercase()) {
        "sans-serif",
        "sansserif" -> FontFamily.SansSerif
        "serif" -> FontFamily.Serif
        "monospace" -> FontFamily.Monospace
        "cursive" -> FontFamily.Cursive
        else -> FontFamily.Default
    }

internal fun parseTextAlign(align: String): TextAlign? =
    when (align.lowercase()) {
        "start" -> TextAlign.Start
        "center" -> TextAlign.Center
        "end" -> TextAlign.End
        "justify" -> TextAlign.Justify
        else -> null
    }

internal fun parseTextDecoration(decoration: String): TextDecoration? =
    when (decoration.lowercase()) {
        "none" -> TextDecoration.None
        "underline" -> TextDecoration.Underline
        "linethrough",
        "line-through" -> TextDecoration.LineThrough
        else -> null
    }

internal fun parseRole(role: String?): Role? =
    when (role?.lowercase()) {
        "button" -> Role.Button
        "checkbox" -> Role.Checkbox
        "switch" -> Role.Switch
        "radiobutton",
        "radio_button" -> Role.RadioButton
        "tab" -> Role.Tab
        "image" -> Role.Image
        "dropdownlist",
        "dropdown_list" -> Role.DropdownList
        else -> null
    }

internal fun parseHorizontalAlignment(align: String?): Alignment.Horizontal =
    when (align) {
        "Start" -> Alignment.Start
        "End" -> Alignment.End
        "CenterHorizontally" -> Alignment.CenterHorizontally
        else -> Alignment.CenterHorizontally
    }

internal fun parseVerticalAlignment(align: String?): Alignment.Vertical =
    when (align) {
        "Top" -> Alignment.Top
        "Bottom" -> Alignment.Bottom
        "CenterVertically" -> Alignment.CenterVertically
        else -> Alignment.CenterVertically
    }

internal fun parseAlignment(align: String?): Alignment =
    when (align) {
        "TopStart" -> Alignment.TopStart
        "TopCenter" -> Alignment.TopCenter
        "TopEnd" -> Alignment.TopEnd
        "CenterStart" -> Alignment.CenterStart
        "Center" -> Alignment.Center
        "CenterEnd" -> Alignment.CenterEnd
        "BottomStart" -> Alignment.BottomStart
        "BottomCenter" -> Alignment.BottomCenter
        "BottomEnd" -> Alignment.BottomEnd
        else -> Alignment.Center
    }
