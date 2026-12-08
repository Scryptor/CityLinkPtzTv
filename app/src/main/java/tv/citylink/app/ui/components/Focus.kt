package tv.citylink.app.ui.components

import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester

/**
 * requestFocus с повторами по кадрам. Цель может быть ещё не прикреплена:
 * элементы LazyColumn/LazyRow создаются на этапе измерения (после LaunchedEffect),
 * содержимое Dialog — в отдельном окне. Обычный вызов тогда падает
 * («FocusRequester is not initialized») и фокус молча теряется.
 */
suspend fun FocusRequester.requestFocusWhenReady(maxFrames: Int = 30) {
    repeat(maxFrames) {
        if (runCatching { requestFocus() }.isSuccess) return
        withFrameNanos { }
    }
}
