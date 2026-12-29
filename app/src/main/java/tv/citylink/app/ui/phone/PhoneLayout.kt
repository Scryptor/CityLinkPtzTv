package tv.citylink.app.ui.phone

import androidx.compose.runtime.staticCompositionLocalOf

/** Включается один раз при запуске. Поворот для видео не меняет граф навигации. */
internal fun usePhoneUi(
    standalone: Boolean,
    television: Boolean,
    x4q: Boolean,
    touch: Boolean,
    smallestWidthDp: Int,
): Boolean = standalone && !television && !x4q && touch && smallestWidthDp in 1 until 600

internal val LocalPhone = staticCompositionLocalOf { false }
