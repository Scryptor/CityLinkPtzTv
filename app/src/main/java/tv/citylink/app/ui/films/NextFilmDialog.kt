package tv.citylink.app.ui.films

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import kotlinx.coroutines.withTimeoutOrNull
import tv.citylink.app.data.FilmContinuation
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.theme.Palette

@Composable
internal fun NextFilmDialog(
    offer: FilmContinuation,
    onDismiss: () -> Unit,
    onOpen: (ContentDto, Boolean) -> Unit,
) {
    val container = LocalAppContainer.current
    var attempt by remember { mutableIntStateOf(0) }
    var card by remember { mutableStateOf<ContentDto?>(null) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(offer.next, attempt) {
        loading = true
        card = withTimeoutOrNull(14_000) { container.backend.filmOrders?.resolve(offer.next) }
        loading = false
    }
    NextFilmPrompt(
        offer, card?.let { container.imageUrl(it.sourceSite, it.imageHash) },
        loading, card != null,
        onPlay = { card?.let { onOpen(it, true) } },
        onCard = { card?.let { onOpen(it, false) } },
        onRetry = { attempt++ }, onDismiss = onDismiss,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NextFilmPrompt(
    offer: FilmContinuation,
    poster: String?,
    loading: Boolean,
    available: Boolean,
    onPlay: () -> Unit,
    onCard: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    val order = offer.order
    val part = offer.next
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Row(
            Modifier.padding(22.dp).widthIn(max = 710.dp).fillMaxWidth()
                .background(Palette.Surface, RoundedCornerShape(20.dp)).padding(26.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!poster.isNullOrEmpty()) {
                AsyncImage(
                    model = poster, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.width(138.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)),
                )
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (order.story) "Дальше по сюжету" else "Следующая часть",
                    color = Palette.Accent, style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    part.title, style = MaterialTheme.typography.headlineSmall, color = Palette.Text,
                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${part.year}  ·  ${order.movies.indexOf(part) + 1} из ${order.movies.size}  ·  ${order.label}",
                    style = MaterialTheme.typography.bodyLarge, color = Palette.TextDim,
                )
                if (!available) Text(if (loading) "Ищем в каталоге…" else "Не удалось найти эту часть в каталоге.",
                    color = Palette.TextDim, style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!loading) {
                        LaunchedEffect(available) { focus.requestFocusWhenReady() }
                        if (available) {
                            ActionButton("Смотреть", onPlay, Modifier.focusRequester(focus), primary = true)
                            ActionButton("Карточка фильма", onCard)
                        } else ActionButton("Найти", onRetry, Modifier.focusRequester(focus))
                    }
                    ActionButton("Закрыть", onDismiss)
                }
            }
        }
    }
}
