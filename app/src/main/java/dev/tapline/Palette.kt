package dev.tapline

import android.content.Context

class Palette(context: Context) {
    val surface = context.getColor(R.color.surface)
    val panel = context.getColor(R.color.panel)
    val key = context.getColor(R.color.key)
    val text = context.getColor(R.color.text)
    val secondary = context.getColor(R.color.secondary)
    val accent = context.getColor(R.color.accent)
    val onAccent = context.getColor(R.color.on_accent)
    val accentPanel = context.getColor(R.color.accent_panel)
    val pressed = context.getColor(R.color.pressed)
    val rule = context.getColor(R.color.rule)
}
