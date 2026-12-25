package com.shieldstream.tv.home

import androidx.compose.ui.graphics.Color

/**
 * D+ IPTV-only visual system, recreated from OwnTV Stage's visual language.
 * Kept local to the IPTV feature so the rest of D+ is unaffected.
 */
internal object IptvSkin {
    val Page = Color(0xFF05080A)
    val Panel = Color(0xFF121A1E)
    val PanelRaised = Color(0xFF182329)
    val PanelSelected = Color(0xFF173B3A)
    val Accent = Color(0xFF63E6D1)
    val Text = Color(0xFFF1F5F3)
    val Body = Color(0xFFC9D3CF)
    val Muted = Color(0xFFA7B3AE)
    val Dim = Color(0xFF6D7A75)
    val Outline = Color.White.copy(alpha = 0.10f)
    val FocusOutline = Accent
    val Scrim = Color(0xB805080A)
    val Error = Color(0xFFFF7777)
    val Info = Color(0xFF72B9D8)
    val FocusText = Color(0xFF07110F)
}
