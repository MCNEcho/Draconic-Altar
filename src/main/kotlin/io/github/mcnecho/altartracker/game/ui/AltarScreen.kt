package io.github.mcnecho.altartracker.game.ui

import io.github.mcnecho.altartracker.AltarTrackerMod
import io.github.mcnecho.altartracker.AltarTrackerMod.log
import io.github.mcnecho.altartracker.game.Tracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.tabs.MenuTabBar
import net.minecraft.client.gui.components.tabs.TabManager
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.client.gui.screens.ConfirmScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/**
 * The /altar screen: vanilla tab bar with Session, Plan and Settings.
 * The first time on a profile, /altar opens [SetupScreen] instead (see [forCommand]).
 */
class AltarScreen : Screen(Component.translatable("altartracker.screen.title")) {
    private val tabManager = TabManager({ addRenderableWidget(it) }, { removeWidget(it) })
    private var tabBar: MenuTabBar? = null
    private var selectedTab = 0
    var sessionTab: SessionTab? = null
        private set
    var planTab: PlanTab? = null
        private set

    override fun init() {
        log.debug("ui", "AltarScreen init ${width}x$height")
        val session = SessionTab(onRestart = ::confirmRestart, onDone = ::onClose)
        sessionTab = session
        planTab?.save()
        val plan = PlanTab(font, onDone = ::onClose)
        planTab = plan
        val bar = MenuTabBar.builder(tabManager, width)
            .addTabs(session, plan, SettingsTab(this, onDone = ::onClose))
            .build()
        tabBar = addRenderableWidget(bar)
        bar.selectTab(selectedTab, false)
        repositionElements()
    }

    /** 0 = Session, 1 = Plan, 2 = Settings. */
    fun selectTab(index: Int) {
        selectedTab = index
        tabBar?.selectTab(index, false)
    }

    override fun repositionElements() {
        val bar = tabBar ?: return
        bar.arrangeElements(width)
        val top = bar.rectangle.bottom()
        tabManager.setTabArea(ScreenRectangle(0, top, width, height - top - FOOTER))
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(graphics, mouseX, mouseY, delta)
        val current = tabManager.currentTab
        selectedTab = tabBar?.tabs?.indexOf(current)?.coerceAtLeast(0) ?: 0
        if (current is SessionTab) current.draw(graphics, font)
        if (current is PlanTab) current.draw(graphics, font)
        if (current is SettingsTab) current.draw(graphics, font)
        graphics.centeredText(
            font,
            Component.translatable("altartracker.screen.log", AltarTrackerMod.logFileForDisplay),
            width / 2, height - 12, 0xFF707070.toInt(),
        )
    }

    /** Vanilla confirm dialog, so a stray click can't end a session. Nothing is deleted either way. */
    private fun confirmRestart() {
        val n = Tracker.session.sacrifices.size
        log.info("ui", "Restart session asked ($n sacrifices)")
        minecraft.gui.setScreen(
            ConfirmScreen(
                { yes ->
                    if (yes) Tracker.restart() else log.info("ui", "Restart cancelled")
                    minecraft.gui.setScreen(this)
                },
                Component.translatable("altartracker.restart.title"),
                Component.translatable("altartracker.restart.body", n),
                Component.translatable("altartracker.session.restart"),
                Component.translatable("gui.cancel"),
            ),
        )
    }

    // removed() runs however the screen goes away (Esc, another screen, disconnect); onClose() only on Esc.
    override fun removed() {
        log.debug("ui", "AltarScreen closed")
        planTab?.save()
        super.removed()
    }

    override fun isPauseScreen() = false

    companion object {
        private const val FOOTER = 16

        /** What /altar opens: the one-time setup card on a profile that hasn't had it, else this screen. */
        fun forCommand(): Screen =
            if (Tracker.profileId != null && !Tracker.profile.setupDone) SetupScreen() else AltarScreen()

        fun open() = Minecraft.getInstance().gui.setScreen(AltarScreen())
    }
}
