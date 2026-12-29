package tv.citylink.app.ui.home

import tv.citylink.app.ui.components.requestFocusWhenReady
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.components.ContentRow
import tv.citylink.app.ui.components.EmptyState
import tv.citylink.app.ui.components.ErrorState
import tv.citylink.app.ui.components.SkeletonRow
import tv.citylink.app.ui.components.TYPE_LABELS
import tv.citylink.app.ui.components.cardKey
import tv.citylink.app.ui.components.rowFocusKey
import tv.citylink.app.ui.nav.openDetail
import tv.citylink.app.ui.nav.Detail
import tv.citylink.app.ui.lists.WatchListResumeRow
import tv.citylink.app.ui.lists.listOperation
import tv.citylink.app.data.WatchList
import tv.citylink.app.ui.theme.Insets
import tv.citylink.app.ui.theme.Palette
import tv.citylink.app.ui.phone.LocalPhone
import tv.citylink.app.ui.phone.PhoneButton

@Composable
fun HomeScreen(nav: NavHostController) {
    val container = LocalAppContainer.current
    val vm = viewModel { HomeViewModel(container.watch, container.content, container.catalog) }
    val state by vm.state.collectAsStateWithLifecycle()
    val picks by vm.picks.collectAsStateWithLifecycle()
    val hero by vm.hero.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    var dismissTarget by remember { mutableStateOf<ContentDto?>(null) }

    var activeLists by remember { mutableStateOf<List<WatchList>?>(null) }
    val listVersion = container.backend.listApi?.changes?.collectAsStateWithLifecycle()?.value
    LaunchedEffect(listVersion) {
        activeLists = listOperation({}) {
            container.backend.watchLists?.lists()?.filter { it.lastId != null && it.resume != null }
        }.orEmpty()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.onResume() }

    Box(Modifier.fillMaxSize()) {
        when (val s = state) {
            HomeUiState.Loading -> Column(Modifier.padding(top = 300.dp)) {
                SkeletonRow("Продолжить просмотр")
                SkeletonRow("Обновления")
            }
            is HomeUiState.Error -> ErrorState(s.message, onRetry = vm::retry)
            HomeUiState.Empty -> EmptyState(
                "Контент ещё не загружен",
                "Синхронизация запускается автоматически — загляните через пару минут.",
            ) { ActionButton("Синхронизировать", onClick = vm::syncNow, primary = true) }
            is HomeUiState.Ready -> {
                // Запрос фокуса при каждом входе на экран (remember, не rememberSaveable): первая карточка или та, с которой ушли на Detail
                var pendingFocus by remember {
                    mutableStateOf(
                        vm.lastFocusKey
                            ?: s.continueItems.firstOrNull()?.let { rowFocusKey("continue", it) }
                            ?: s.updates.firstOrNull()?.let { rowFocusKey("updates", it) }
                            ?: s.history.firstOrNull()?.let { rowFocusKey("history", it) }
                            ?: HOME_SECTIONS.firstNotNullOfOrNull { section ->
                                picks[section]?.firstOrNull()?.let { rowFocusKey(section.key, it) }
                            },
                    )
                }
                LaunchedEffect(activeLists) {
                    val restore = pendingFocus
                    if (restore?.startsWith("list/") == true && activeLists?.none { "list/${it.id}" == restore } == true)
                        pendingFocus = s.continueItems.firstOrNull()?.let { rowFocusKey("continue", it) }
                            ?: s.updates.firstOrNull()?.let { rowFocusKey("updates", it) }
                }
                Column(Modifier.fillMaxSize()) {
                    HeroArea(hero, Modifier.fillMaxWidth().height(290.dp))
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 48.dp),
                    ) {
                        fun row(title: String, items: List<ContentDto>, key: String, onNearEnd: () -> Unit = {}, longClick: Boolean = false) {
                            if (items.isEmpty()) return
                            item(key = key) {
                                ContentRow(
                                    title = title,
                                    items = items,
                                    onItemClick = { nav.openDetail(it, container) },
                                    onItemFocus = {
                                        vm.onFocus(it, rowFocusKey(key, it))
                                        pendingFocus = null
                                    },
                                    onLongClick = if (longClick) { { dismissTarget = it } } else null,
                                    onNearEnd = onNearEnd,
                                    focusKey = pendingFocus,
                                    rowKey = key,
                                )
                            }
                        }
                        row("Продолжить просмотр", s.continueItems, "continue", longClick = true)
                        val lists = activeLists.orEmpty()
                        if (lists.isNotEmpty()) item(key = "watchLists") {
                            WatchListResumeRow(lists, pendingFocus, { item, key ->
                                vm.onFocus(item, key)
                                pendingFocus = null
                            }) { nav.navigate(Detail(listEntryId = it)) }
                        }
                        row("Обновления", s.updates, "updates", onNearEnd = vm::loadMoreUpdates)
                        row("Недавно просмотренные", s.history, "history")
                        for (section in HOME_SECTIONS) {
                            row(section.label, picks[section].orEmpty(), section.key, onNearEnd = { vm.loadMorePicks(section) })
                        }
                    }
                }
            }
        }

        message?.let { msg ->
            LaunchedEffect(msg) { delay(3000); vm.clearMessage() }
            Text(
                msg,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 40.dp)
                    .background(Palette.Surface, RoundedCornerShape(12.dp))
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            )
        }
    }

    dismissTarget?.let { item ->
        ConfirmDialog(
            title = "Убрать «${item.title}» из «Продолжить просмотр»?",
            confirm = "Убрать",
            onConfirm = { vm.dismiss(item.id); dismissTarget = null },
            onDismiss = { dismissTarget = null },
        )
    }
}

@Composable
private fun HeroArea(item: ContentDto?, modifier: Modifier) {
    val container = LocalAppContainer.current
    AnimatedContent(
        targetState = item,
        transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(300)) },
        contentKey = { it?.cardKey() },
        modifier = modifier,
        label = "hero",
    ) { c ->
        Box(Modifier.fillMaxSize()) {
            if (c == null) return@Box
            val url = container.imageUrl(c.sourceSite, c.imageHash)
            if (url != null) {
                AsyncImage(
                    model = url,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier.align(Alignment.TopEnd).fillMaxHeight().fillMaxWidth(0.55f),
                )
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.horizontalGradient(0.35f to Palette.Bg, 0.75f to Palette.Bg.copy(alpha = 0.55f), 1f to Color.Transparent),
                ),
            )
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Palette.Bg)))
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth(0.55f).padding(start = Insets.Horizontal, bottom = 12.dp),
            ) {
                Text(c.title, style = MaterialTheme.typography.displaySmall, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val meta = buildList {
                    if (c.ratingKp > 0) add("КП ${"%.1f".format(java.util.Locale.US, c.ratingKp)}")
                    if (c.year > 0) add(c.year.toString())
                    TYPE_LABELS[c.contentType]?.let(::add)
                    if (c.genres.isNotEmpty()) add(c.genres.take(3).joinToString(", ") { it.title })
                }.joinToString("  ·  ")
                Spacer(Modifier.height(6.dp))
                Text(meta, style = MaterialTheme.typography.titleMedium, color = Palette.Accent)
                if (c.description.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        c.description,
                        style = MaterialTheme.typography.bodyLarge,
                        color = Palette.TextDim,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun ConfirmDialog(title: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    if (LocalPhone.current) {
        Dialog(onDismissRequest = onDismiss) {
            Column(Modifier.background(Palette.Surface, RoundedCornerShape(18.dp)).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = Palette.Text)
                PhoneButton(confirm, Modifier.fillMaxWidth(), onClick = onConfirm)
                PhoneButton("Отмена", Modifier.fillMaxWidth(), primary = true, onClick = onDismiss)
            }
        }
        return
    }
    val cancel = remember { FocusRequester() }
    LaunchedEffect(Unit) { cancel.requestFocusWhenReady() }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.width(560.dp).background(Palette.Surface, RoundedCornerShape(16.dp)).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall, color = Palette.Text)
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                // Без заливки акцентом: фокус по умолчанию на «Отмена», а зелёная кнопка
                // рядом читалась бы как выбранная.
                ActionButton(confirm, onClick = onConfirm)
                ActionButton("Отмена", onClick = onDismiss, modifier = Modifier.focusRequester(cancel))
            }
        }
    }
}
