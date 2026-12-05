package com.mukutobi233.island.ui

import android.app.Activity
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

val LocalTopBarBlurEnabled = staticCompositionLocalOf { true }

@Composable
fun MukuIslandTheme(
    content: @Composable () -> Unit,
) {
    val controller = remember { ThemeController(ColorSchemeMode.System) }
    val blurSupported = remember { Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU }

    MiuixTheme(controller = controller) {
        val surface = MiuixTheme.colorScheme.surface
        val isDark = 0.2126f * surface.red + 0.7152f * surface.green + 0.0722f * surface.blue < 0.5f
        val view = LocalView.current
        if (!view.isInEditMode) {
            SideEffect {
                val window = (view.context as? Activity)?.window ?: return@SideEffect
                val insetsController = WindowCompat.getInsetsController(window, view)
                insetsController.isAppearanceLightStatusBars = !isDark
                insetsController.isAppearanceLightNavigationBars = !isDark
            }
        }
        CompositionLocalProvider(LocalTopBarBlurEnabled provides blurSupported) {
            content()
        }
    }
}
