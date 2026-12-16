package io.github.mcnecho.altartracker.game.ui

import net.minecraft.client.gui.components.AbstractSliderButton
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import kotlin.math.roundToInt

/**
 * A vanilla slider over whole numbers. [onCommit] runs once when the player lets go (or after an
 * arrow-key step), not on every pixel of a drag, so a drag is one save and one log line.
 */
class IntSlider(
    width: Int,
    private val min: Int,
    private val max: Int,
    initial: Int,
    private val label: (Int) -> Component,
    private val onCommit: (Int) -> Unit,
) : AbstractSliderButton(0, 0, width, 20, Component.empty(), fraction(initial, min, max)) {
    var current = initial.coerceIn(min, max)
        private set
    private var committed = current

    init { updateMessage() }

    override fun updateMessage() { message = label(current) }

    override fun applyValue() { current = (min + value * (max - min)).roundToInt().coerceIn(min, max) }

    override fun onRelease(event: MouseButtonEvent) {
        super.onRelease(event)
        commit()
    }

    override fun keyPressed(event: KeyEvent): Boolean = super.keyPressed(event).also { if (it) commit() }

    private fun commit() {
        if (current != committed) { committed = current; onCommit(current) }
    }

    private companion object {
        fun fraction(v: Int, min: Int, max: Int) = (v.coerceIn(min, max) - min).toDouble() / (max - min)
    }
}
