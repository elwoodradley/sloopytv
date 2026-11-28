package tv.sloopy.ui.common

// Android's KeyEvent.repeatCount and eventTime, read off the desktop's AWT key event.
internal val Any.repeatCount: Int get() = tv.sloopy.desktop.KeyRepeat.repeatCount(this)
internal val Any.eventTime: Long get() = (this as? java.awt.event.KeyEvent)?.`when` ?: System.currentTimeMillis()
