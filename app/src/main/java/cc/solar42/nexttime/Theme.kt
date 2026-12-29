package cc.solar42.nexttime

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily

val titleFace = FontFamily(Font(R.font.title))
val themes = listOf("苔绿", "海盐蓝", "晚霞粉", "暖杏")
val appearances = listOf("跟随系统", "浅色", "深色")
internal val palette = listOf(
    listOf(0xFFF7F2E7,0xFFFFFDF7,0xFF506E43,0xFFB5493A,0xFF1D2420,0xFF26312B,0xFFA6D9BC,0xFFFFAC96),
    listOf(0xFFF1F6FA,0xFFFAFDFF,0xFF35617E,0xFF9F414C,0xFF1B232B,0xFF24323F,0xFFA8D4EF,0xFFFFB7BF),
    listOf(0xFFFBF3F6,0xFFFFFBFC,0xFF8C4F63,0xFF9C3647,0xFF291E26,0xFF382934,0xFFEFB5CB,0xFFFFADB9),
    listOf(0xFFFCF5E9,0xFFFFFCF6,0xFF855831,0xFFA04024,0xFF2B231C,0xFF3A2F25,0xFFF0C199,0xFFFFB995)
)
@Composable fun swatch(i: Int) = Color(palette[i][if(colors.background.luminance()<.5f) 6 else 2])
val colors @Composable get() = MaterialTheme.colorScheme

@Composable fun PaperTheme(j: Journal?, content: @Composable (Boolean) -> Unit) {
    val dark = when(j?.appearance) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
    val (paper,card,accent,stamp) = palette[j?.theme ?: 0].drop(if (dark) 4 else 0).map { Color(it) }
    val ink = if (dark) Color(0xFFF3EFE6) else Color(0xFF292C26)
    val muted = if (dark) Color(0xFFC0BFB8) else Color(0xFF64645D)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(primary=accent,onPrimary=paper,background=paper,onBackground=ink,surface=card,
        surfaceContainer=card,surfaceContainerHigh=card,onSurface=ink,onSurfaceVariant=muted,
        outline=muted.copy(alpha=.65f),outlineVariant=accent.copy(alpha=.20f),error=stamp,
        secondaryContainer=accent.copy(alpha=.15f),onSecondaryContainer=accent)
    MaterialTheme(colorScheme=scheme) { content(dark) }
}
