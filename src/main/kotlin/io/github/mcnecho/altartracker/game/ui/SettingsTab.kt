package io.github.mcnecho.altartracker.game.ui

import io.github.mcnecho.altartracker.AltarTrackerMod.log
import io.github.mcnecho.altartracker.AltarTrackerMod
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.tabs.Tab
import net.minecraft.client.gui.layouts.Layout
import net.minecraft.client.gui.layouts.LinearLayout
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.util.Util
import java.util.function.Consumer
import io.github.mcnecho.altartracker.game.Tracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.CycleButton
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/**
 * Settings tab, in three labelled groups so the eye finds a setting by topic instead of scanning a
 * wall of buttons: the tracker panel, how you trade, and your SkyBlock setup (per profile).
 * Vanilla buttons and sliders only, two columns, like Minecraft's own options.
 */
class SettingsTab(private val screen: Screen, onDone: () -> Unit) : Tab {
    private class Section(val title: String, val widgets: List<AbstractWidget>)

    private val sections: List<Section>
    private var area = ScreenRectangle(0, 0, 0, 0)
    private var headerYs = IntArray(0)
    private var left = 0

    private val bottom = LinearLayout.horizontal().spacing(8).also { row ->
        row.addChild(Button.builder(Component.translatable("altartracker.settings.open_folder")) {
            log.info("ui", "Opened the mod folder")
            Util.getPlatform().openPath(AltarTrackerMod.configDir)
        }.width(100).tooltip(Tooltip.create(Component.translatable("altartracker.settings.open_folder.tip"))).build())
        row.addChild(Button.builder(Component.translatable("altartracker.settings.edit_gui")) {
            log.info("ui", "Edit GUI position opened")
            Minecraft.getInstance().gui.setScreen(HudEditScreen(screen))
        }.width(100).tooltip(Tooltip.create(Component.translatable("altartracker.settings.edit_gui.tip"))).build())
        row.addChild(Button.builder(Component.translatable("gui.done")) { onDone() }.width(100).build())
    }

    init {
        val w = COLUMN
        val panel = listOf(
            CycleButton.onOffBuilder(Tracker.settings.overlayEnabled)
                .create(0, 0, w, 20, Component.translatable("altartracker.settings.overlay")) { _, on -> Tracker.updateSettings { it.copy(overlayEnabled = on) } },
            CycleButton.onOffBuilder(Tracker.settings.overlayOnlyAtAltar)
                .create(0, 0, w, 20, Component.translatable("altartracker.settings.only_at_altar")) { _, on -> Tracker.updateSettings { it.copy(overlayOnlyAtAltar = on) } },
        )
        // Per-profile: disabled until Hypixel has said which profile you're on.
        val p = Tracker.profile
        val tax = CycleButton.onOffBuilder(p.reducedBazaarTax)
            .create(0, 0, w, 20, Component.translatable("altartracker.settings.reduced_tax")) { _, on -> Tracker.updateProfile { it.copy(reducedBazaarTax = on) } }
            .also { it.setTooltip(Tooltip.create(Component.translatable("altartracker.settings.reduced_tax.tip"))) }
        val setup = listOf(
            mythicSlider(w, p.mythicEndermiteLevel) { lvl -> Tracker.updateProfile { it.copy(mythicEndermiteLevel = lvl, setupDone = true) } },
            attributeSlider(w, "essence_of_dragons", p.essenceOfDragons) { v -> Tracker.updateProfile { it.copy(essenceOfDragons = v) } },
            attributeSlider(w, "echo_of_essence", p.echoOfEssence) { v -> Tracker.updateProfile { it.copy(echoOfEssence = v) } },
            attributeSlider(w, "echo_of_echoes", p.echoOfEchoes) { v -> Tracker.updateProfile { it.copy(echoOfEchoes = v) } },
        )
        if (Tracker.profileId == null) {
            for (widget in setup + tax) {
                widget.active = false
                widget.setTooltip(Tooltip.create(Component.translatable("altartracker.settings.needs_profile")))
            }
        }
        sections = listOf(
            Section("Tracker panel", panel),
            Section("Trading", listOf(buyStyleButton(w), sellStyleButton(w), tax)),
            Section("Your setup" + (if (Tracker.profileId == null) " (needs /profileid)" else ""), setup),
        )
    }

    override fun getTabTitle(): Component = Component.translatable("altartracker.tab.settings")
    override fun getTabExtraNarration(): Component = Component.empty()
    override fun visitChildren(visitor: Consumer<AbstractWidget>) {
        sections.forEach { it.widgets.forEach(visitor) }
        bottom.visitWidgets(visitor)
    }
    override fun getLayout(): Layout = bottom

    override fun doLayout(rect: ScreenRectangle) {
        area = rect
        bottom.arrangeElements()
        bottom.setPosition(rect.left() + (rect.width() - bottom.width) / 2, rect.bottom() - bottom.height - 8)
        // Roomy spacing when it fits, tighter on a small window.
        val rows = sections.sumOf { (it.widgets.size + 1) / 2 }
        val roomy = rows * 24 + sections.size * 18
        val compact = roomy > bottom.y - rect.top() - 8
        val rowStep = if (compact) 21 else 24
        val headerH = if (compact) 13 else 16
        left = rect.left() + (rect.width() - (2 * COLUMN + GAP)) / 2
        var y = rect.top() + (if (compact) 4 else 8)
        headerYs = IntArray(sections.size)
        sections.forEachIndexed { i, section ->
            headerYs[i] = y
            y += headerH
            section.widgets.forEachIndexed { j, w ->
                w.setPosition(left + (j % 2) * (COLUMN + GAP), y + (j / 2) * rowStep)
            }
            y += ((section.widgets.size + 1) / 2) * rowStep + (if (compact) 2 else 4)
        }
    }

    fun draw(graphics: GuiGraphicsExtractor, font: Font) {
        sections.forEachIndexed { i, s -> Style.section(graphics, font, s.title, left, headerYs[i], 2 * COLUMN + GAP) }
    }

    companion object {
        const val COLUMN = 150
        const val GAP = 8

        fun buyStyleButton(width: Int) = CycleButton.booleanBuilder(
            Component.translatable("altartracker.settings.buy_orders"),
            Component.translatable("altartracker.settings.insta_buy"),
            Tracker.settings.buyOrders,
        ).create(0, 0, width, 20, Component.translatable("altartracker.settings.buy_style")) { _, v -> Tracker.updateSettings { it.copy(buyOrders = v) } }

        fun sellStyleButton(width: Int) = CycleButton.booleanBuilder(
            Component.translatable("altartracker.settings.sell_offers"),
            Component.translatable("altartracker.settings.insta_sell"),
            Tracker.settings.sellOffers,
        ).create(0, 0, width, 20, Component.translatable("altartracker.settings.sell_style")) { _, v -> Tracker.updateSettings { it.copy(sellOffers = v) } }
            .also { it.setTooltip(Tooltip.create(Component.translatable("altartracker.settings.sell_style.tip"))) }

        /** 0 means no Mythic Endermite: other rarities don't have the altar perk. */
        fun mythicSlider(width: Int, level: Int?, onCommit: (Int?) -> Unit) = IntSlider(
            width, 0, 100, level ?: 0,
            label = { v ->
                Component.translatable("altartracker.settings.mythic", if (v == 0) Component.translatable("altartracker.settings.mythic.none") else Component.literal("$v"))
            },
            onCommit = { v -> onCommit(v.takeIf { it > 0 }) },
        ).also { it.setTooltip(Tooltip.create(Component.translatable("altartracker.settings.mythic.tip"))) }

        private fun attributeSlider(width: Int, key: String, level: Int, onCommit: (Int) -> Unit) = IntSlider(
            width, 0, 10, level,
            label = { v -> Component.translatable("altartracker.settings.$key", v) },
            onCommit = onCommit,
        ).also { it.setTooltip(Tooltip.create(Component.translatable("altartracker.settings.attribute.tip"))) }
    }
}
