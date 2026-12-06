package com.darkmatter.ilmok.platform

import com.darkmatter.ilmok.TrayLabels
import java.awt.*
import java.awt.image.BufferedImage
import java.nio.channels.FileChannel
import java.nio.file.*
import java.nio.file.StandardOpenOption.*
import javax.swing.SwingUtilities

/** A second launch leaves a wake request; the OS releases the lock even after a crash. */
class SingleInstance private constructor(private val channel: FileChannel, private val wake: Path) : AutoCloseable {
    fun requested() = Files.deleteIfExists(wake)
    override fun close() = channel.close()
    companion object {
        fun acquire(dir: Path): SingleInstance? {
            Files.createDirectories(dir)
            val channel = FileChannel.open(dir.resolve("instance.lock"), CREATE, WRITE)
            val wake = dir.resolve("open-window")
            if (channel.tryLock() != null) return SingleInstance(channel, wake)
            channel.close()
            Files.write(wake, byteArrayOf(), CREATE, WRITE)
            return null
        }
    }
}

class DesktopTray(private val labels: TrayLabels, private val open: (String?) -> Unit, private val sync: () -> Unit, private val quit: () -> Unit) : AutoCloseable {
    private var icon: TrayIcon? = null
    private val last = MenuItem(labels.waiting).apply { isEnabled = false }
    private var lastReport: String? = null
    val available get() = icon != null

    fun install() {
        if (!SystemTray.isSupported()) return
        val image = BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB)
        image.createGraphics().apply {
            color = Color(23, 104, 89)
            fillRoundRect(0, 0, 32, 32, 8, 8)
            color = Color.WHITE
            fillRoundRect(7, 7, 18, 3, 2, 2)
            fillRoundRect(7, 14, 14, 3, 2, 2)
            fillRoundRect(7, 21, 10, 3, 2, 2)
            dispose()
        }
        val menu = PopupMenu()
        fun item(label: String, action: () -> Unit) = MenuItem(label).apply { addActionListener { action() } }
        menu.add(item(labels.open) { open(null) })
        menu.add(item(labels.sync, sync))
        menu.add(last)
        menu.addSeparator()
        menu.add(item(labels.quit, quit))
        val tray = TrayIcon(image, labels.application, menu).apply {
            isImageAutoSize = true
            addActionListener { open(lastReport) }
        }
        try { SystemTray.getSystemTray().add(tray); icon = tray } catch (_: AWTException) { }
    }
    fun lastSuccess(label: String) { last.label = label }
    fun notify(id: String, title: String, body: String) {
        val tray = checkNotNull(icon)
        SwingUtilities.invokeLater {
            lastReport = id
            tray.displayMessage(title, body, TrayIcon.MessageType.INFO)
        }
    }
    override fun close() { icon?.let { SystemTray.getSystemTray().remove(it) } }
}
