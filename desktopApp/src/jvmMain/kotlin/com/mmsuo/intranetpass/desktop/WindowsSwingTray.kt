package com.mmsuo.intranetpass.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import java.awt.Font
import java.awt.GraphicsEnvironment
import java.awt.MouseInfo
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.JDialog
import javax.swing.JMenuItem
import javax.swing.JPopupMenu
import javax.swing.JSeparator
import javax.swing.SwingUtilities
import javax.swing.UIManager

/**
 * Windows 托盘菜单中文字体候选 / CJK font candidates for Swing tray menus.
 *
 * Compose [androidx.compose.ui.window.Tray] 固定用 AWT [java.awt.PopupMenu]，在 Windows 上
 * 中文常显示为 □。Swing [JPopupMenu] 走 Unicode/2D 路径，配合雅黑等字体可正常显示。
 *
 * 仅 Windows 使用本实现；其他平台继续用 Compose Tray。
 */
object WindowsSwingTrayFonts {
    private val candidates = listOf(
        "Microsoft YaHei UI",
        "Microsoft YaHei",
        "微软雅黑",
        "Noto Sans CJK SC",
        "Source Han Sans SC",
        "SimSun",
        Font.DIALOG,
    )

    fun menuFont(
        size: Int = 13,
        availableFamilies: Set<String> = GraphicsEnvironment
            .getLocalGraphicsEnvironment()
            .availableFontFamilyNames
            .toSet(),
    ): Font {
        val family = candidates.firstOrNull { it in availableFamilies } ?: Font.DIALOG
        return Font(family, Font.PLAIN, size)
    }

    fun resolveFamily(
        availableFamilies: Set<String> = GraphicsEnvironment
            .getLocalGraphicsEnvironment()
            .availableFontFamilyNames
            .toSet(),
    ): String = candidates.firstOrNull { it in availableFamilies } ?: Font.DIALOG
}

sealed class SwingTrayEntry {
    data class Item(val text: String, val onClick: () -> Unit) : SwingTrayEntry()
    data object Separator : SwingTrayEntry()
}

/**
 * Windows 专用系统托盘：AWT [TrayIcon] + Swing [JPopupMenu]（避免 Compose Tray 中文豆腐块）。
 * 菜单挂在零尺寸 [JDialog] 载体上，以便在光标处弹出。
 */
@Composable
fun WindowsSwingTray(
    icon: Painter,
    tooltip: String,
    onAction: () -> Unit,
    menu: List<SwingTrayEntry>,
) {
    val currentOnAction by rememberUpdatedState(onAction)
    val currentMenu by rememberUpdatedState(menu)
    val currentTooltip by rememberUpdatedState(tooltip)

    val awtIcon = remember(icon) {
        // Match Compose Tray Windows size (Tray.desktop.kt uses 16x16).
        icon.toAwtImage(Density(1f), LayoutDirection.Ltr, Size(16f, 16f))
    }

    val host = remember {
        SwingTrayHost(
            icon = awtIcon,
            onAction = { currentOnAction() },
        )
    }

    SideEffect {
        host.setTooltip(currentTooltip)
        host.setIcon(awtIcon)
        host.setMenu(currentMenu)
    }

    DisposableEffect(Unit) {
        host.install()
        onDispose { host.uninstall() }
    }
}

private class SwingTrayHost(
    icon: java.awt.Image,
    private val onAction: () -> Unit,
) {
    private val menuFont: Font = WindowsSwingTrayFonts.menuFont()

    private val menuCarrier = JDialog().apply {
        isUndecorated = true
        isAlwaysOnTop = true
        setSize(0, 0)
        defaultCloseOperation = JDialog.DO_NOTHING_ON_CLOSE
    }

    private val popup = object : JPopupMenu() {
        override fun firePopupMenuWillBecomeInvisible() {
            super.firePopupMenuWillBecomeInvisible()
            SwingUtilities.invokeLater { menuCarrier.isVisible = false }
        }
    }.apply {
        font = menuFont
    }

    private val trayIcon = TrayIcon(icon).apply {
        isImageAutoSize = true
        addActionListener { onAction() }
        addMouseListener(
            object : MouseAdapter() {
                override fun mouseReleased(e: MouseEvent) {
                    if (e.isPopupTrigger || e.button == MouseEvent.BUTTON3) {
                        showMenuAtPointer()
                    }
                }

                override fun mousePressed(e: MouseEvent) {
                    if (e.isPopupTrigger) {
                        showMenuAtPointer()
                    }
                }
            },
        )
    }

    private var menuEntries: List<SwingTrayEntry> = emptyList()
    private var installed = false

    fun setTooltip(tooltip: String) {
        if (trayIcon.toolTip != tooltip) {
            trayIcon.toolTip = tooltip
        }
    }

    fun setIcon(image: java.awt.Image) {
        if (trayIcon.image !== image) {
            trayIcon.image = image
        }
    }

    fun setMenu(entries: List<SwingTrayEntry>) {
        menuEntries = entries
        // Rebuild eagerly so the next right-click is instant; also safe if menu is open.
        if (SwingUtilities.isEventDispatchThread()) {
            rebuildPopup()
        } else {
            SwingUtilities.invokeLater { rebuildPopup() }
        }
    }

    fun install() {
        if (installed) return
        UIManager.put("MenuItem.font", menuFont)
        UIManager.put("PopupMenu.font", menuFont)
        SystemTray.getSystemTray().add(trayIcon)
        installed = true
    }

    fun uninstall() {
        if (!installed) return
        runCatching { SystemTray.getSystemTray().remove(trayIcon) }
        menuCarrier.dispose()
        installed = false
    }

    private fun rebuildPopup() {
        popup.removeAll()
        for (entry in menuEntries) {
            when (entry) {
                is SwingTrayEntry.Separator -> popup.add(JSeparator())
                is SwingTrayEntry.Item -> {
                    popup.add(
                        JMenuItem(entry.text).apply {
                            font = menuFont
                            addActionListener { entry.onClick() }
                        },
                    )
                }
            }
        }
    }

    private fun showMenuAtPointer() {
        SwingUtilities.invokeLater {
            rebuildPopup()
            val point = MouseInfo.getPointerInfo()?.location ?: return@invokeLater
            menuCarrier.isVisible = true
            menuCarrier.toFront()
            // 把零尺寸载体移到光标附近，菜单尽量出现在指针上方（托盘通常在屏幕底边）。
            // Size/position the carrier so the menu appears at the cursor (above it when possible).
            popup.pack()
            val menuSize = popup.preferredSize
            menuCarrier.setLocation(point.x, point.y - menuSize.height)
            popup.show(menuCarrier, 0, 0)
        }
    }
}
