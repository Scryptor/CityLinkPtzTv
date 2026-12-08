package tv.citylink.app.ui

import androidx.compose.runtime.staticCompositionLocalOf
import tv.citylink.app.AppContainer

val LocalAppContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer not provided") }
