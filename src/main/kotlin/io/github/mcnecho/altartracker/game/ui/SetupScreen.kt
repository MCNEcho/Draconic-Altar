package io.github.mcnecho.altartracker.game.ui

import io.github.mcnecho.altartracker.AltarTrackerMod.log
import io.github.mcnecho.altartracker.game.Tracker
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.CycleButton
import net.minecraft.client.gui.components.MultiLineTextWidget
import net.minecraft.client.gui.layouts.LinearLayout
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/**
 * First-run card, once per profile: the two answers that change the numbers most. Everything else has
 * a sensible default and lives in the Settings tab. Esc leaves without saving; /altar asks again.
 */
class SetupScreen : Screen(Component.translatable("altartracker.setup.title")) {
    private val layout = LinearLayout.vertical().spacing(8)
    private var buyOrders = Tracker.settings.buyOrders
    private var mythic: Int? = Tracker.profile.mythicEndermiteLevel

    override fun init() {
        log.info("ui", "First-run setup shown for profile ${Tracker.profileId}")
        layout.defaultCellSetting().alignHorizontallyCenter()
        layout.addChild(MultiLineTextWidget(Component.translatable("altartracker.setup.intro"), font).setMaxWidth(300).setCentered(true))
        val slider = SettingsTab.mythicSlider(220, mythic) { mythic = it }
        layout.addChild(slider)
        layout.addChild(
            CycleButton.booleanBuilder(
                Component.translatable("altartracker.settings.buy_orders"),
                Component.translatable("altartracker.settings.insta_buy"),
                buyOrders,
            ).create(0, 0, 220, 20, Component.translatable("altartracker.settings.buy_style")) { _, v -> buyOrders = v },
        )
        layout.addChild(
            Button.builder(Component.translatable("altartracker.setup.start")) {
                // The slider commits on release; read its value too in case the last change was a key press.
                Tracker.completeSetup(slider.current.takeIf { it > 0 }, buyOrders)
                AltarScreen.open()
            }.width(220).build(),
        )
        layout.visitWidgets { addRenderableWidget(it) }
        repositionElements()
    }

    override fun repositionElements() {
        layout.arrangeElements()
        layout.setPosition((width - layout.width) / 2, maxOf(40, (height - layout.height) / 2 + 8))
    }

    // The card is drawn behind the widgets, then the title on top of the card.
    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractBackground(graphics, mouseX, mouseY, delta)
        Style.panel(graphics, layout.x - 16, layout.y - 30, layout.width + 32, layout.height + 46, accent = Style.ACCENT)
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(graphics, mouseX, mouseY, delta)
        graphics.centeredText(font, title, width / 2, layout.y - 20, Style.ACCENT)
    }

    override fun isPauseScreen() = false
}
