package com.amc.ui.layout

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// The one answer to "what kind of screen is this?". The frames decide
// it and provide it; screens read it and never measure the window or ask the platform for their layout, so a layout
// made for one kind of screen cannot change another's.

/** The kind of screen a page is laid out for; each has its own frame and, where pages differ, its own arrangement. */
enum class LayoutClass {
    /** A phone: the bottom bar and one column. */
    Phone,

    /** A tablet, a foldable opened, or a phone on its side that is too short for the bottom bar: the rail. */
    Tablet,

    /** The desktop app: the sidebar and the title strip. */
    Desktop,
}

/**
 * Material 3's medium window class starts here: below it a phone's layout, from it a tablet's. 600 dp.
 */
val MediumWindowWidth: Dp = 600.dp

/** Material 3's expanded window class starts here: wide tablets and the desktop. 840 dp. */
val ExpandedWindowWidth: Dp = 840.dp

/** The window's width, for choosing a layout by size. */
@Composable
fun windowWidth(): Dp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }

/** Material 3's compact height ends here: a window shorter than this and wider than tall is a phone on its side. */
val ShortWindowHeight: Dp = 480.dp

/**
 * The class for a window of [width] by [height] on the desktop app or not ([desktop]). The frames call it once; the rule
 * is the rail's: from 600 dp wide, or short and wider than tall.
 */
fun layoutClassFor(width: Dp, height: Dp, desktop: Boolean): LayoutClass = when {
    desktop -> LayoutClass.Desktop
    width >= MediumWindowWidth || (height < ShortWindowHeight && width > height) -> LayoutClass.Tablet
    else -> LayoutClass.Phone
}

/** The class a frame provides; null outside a frame (sign-in, previews), where [layoutClass] works it out. */
val LocalLayoutClass = staticCompositionLocalOf<LayoutClass?> { null }

/** Lays out [content] as [layoutClass]: called by each frame (phone, tablet, desktop) around its page. */
@Composable
fun ProvideLayoutClass(layoutClass: LayoutClass, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutClass provides layoutClass, content = content)
}

/**
 * The kind of screen this page is laid out for: the frame's, or, outside a frame (a preview, tests), worked out
 * from the window's size alone, Phone or Tablet, as the pages did before the frames said it.
 */
@Composable
fun layoutClass(): LayoutClass = LocalLayoutClass.current ?: run {
    val size = LocalWindowInfo.current.containerSize
    with(LocalDensity.current) { layoutClassFor(size.width.toDp(), size.height.toDp(), desktop = false) }
}

/** True on phones: one column, the bottom bar, the add button floating. */
@Composable
fun isPhoneLayout(): Boolean = layoutClass() == LayoutClass.Phone

/**
 * True on a tablet or the desktop at least [ExpandedWindowWidth] wide: room for a list beside its detail, or several
 * columns. Never true on a phone, so a wide layout cannot reach phones.
 */
@Composable
fun isWideLayout(): Boolean = layoutClass() != LayoutClass.Phone && windowWidth() >= ExpandedWindowWidth

/**
 * True when a part [available] wide (a `BoxWithConstraints`' `maxWidth`) may show two panes or a table side by side:
 * at least [ExpandedWindowWidth], and never on a phone.
 */
@Composable
fun fitsTwoPanes(available: Dp): Boolean = !isPhoneLayout() && available >= ExpandedWindowWidth
