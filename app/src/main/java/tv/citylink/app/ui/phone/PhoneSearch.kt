package tv.citylink.app.ui.phone

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.components.cardKey
import tv.citylink.app.ui.films.FilmSearchAction
import tv.citylink.app.ui.nav.Detail
import tv.citylink.app.ui.nav.Player
import tv.citylink.app.ui.nav.openDetail
import tv.citylink.app.ui.search.*
import tv.citylink.app.ui.theme.Palette

@Composable
internal fun PhoneSearch(nav: NavHostController) {
    val app = LocalAppContainer.current
    val vm = viewModel { SearchViewModel(app.search) }
    val recent = viewModel { RecentSearchesViewModel(app.settings.searchHistory, app.watch) }
    val query by vm.query.collectAsStateWithLifecycle()
    val type by vm.type.collectAsStateWithLifecycle()
    val state by vm.results.collectAsStateWithLifecycle()
    val connected by app.networkAvailable.collectAsStateWithLifecycle()
    val pending = state == SearchUiState.Loading || (state as? SearchUiState.Results)?.loadingMore == true
    LaunchedEffect(connected, pending) {
        if (!connected && pending) vm.onNetworkLost()
    }
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(vm::setQuery)
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                .background(Palette.Card, RoundedCornerShape(16.dp)).padding(start = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, null, tint = Palette.TextDim)
            BasicTextField(
                query, vm::setQuery, Modifier.weight(1f).padding(start = 8.dp).heightIn(min = 48.dp)
                    .onPreviewKeyEvent { event ->
                        // Не отдаём отпускание Enter первой кнопке шапки после закрытия клавиатуры.
                        if (event.key != Key.Enter && event.key != Key.NumPadEnter) return@onPreviewKeyEvent false
                        if (event.type == KeyEventType.KeyUp) focus.clearFocus()
                        true
                    },
                singleLine = true, textStyle = TextStyle(color = Palette.Text, fontSize = 16.sp),
                cursorBrush = SolidColor(PhoneGreen), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                decorationBox = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) Text("Название фильма или сериала", color = Palette.TextDim,
                            fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        field()
                    }
                },
            )
            if (query.isNotEmpty()) PhoneIcon(Icons.Rounded.Close, "Очистить запрос", onClick = vm::clear)
            PhoneIcon(Icons.Rounded.Mic, "Голосовой поиск", color = PhoneGreen) {
                focus.clearFocus()
                try {
                    voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU"))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, "Голосовой поиск недоступен", Toast.LENGTH_SHORT).show()
                }
            }
        }
        PhoneTabs(SEARCH_TYPES, type, vm::setType)
        when (val result = state) {
            SearchUiState.Idle -> {
                val rows by recent.rows.collectAsStateWithLifecycle(initialValue = emptyList())
                if (rows.isEmpty()) PhoneMessage("Введите хотя бы два символа")
                else SearchHistoryRows(rows, recent, open = { row ->
                    focus.clearFocus()
                    val entry = row.entry
                    vm.recentOpened(entry)
                    if (row.resume != null) {
                        recent.resume(entry)
                        nav.navigate(Player(entry.contentId, row.resume.episodeId))
                    } else nav.navigate(Detail(id = entry.contentId, searchQuery = entry.query, searchType = entry.type))
                }, repeat = { focus.clearFocus(); vm.repeatSearch(it.entry) })
            }
            SearchUiState.Loading -> PhoneLoading()
            SearchUiState.Empty -> PhoneMessage("Ничего не найдено")
            is SearchUiState.Error -> PhoneMessage(result.message, "Повторить", vm::retry)
            is SearchUiState.Results -> key(result.query, result.type) {
                val grid = rememberLazyGridState()
                LaunchedEffect(result.focusKey) {
                    val target = result.focusKey ?: return@LaunchedEffect
                    val index = result.items.indexOfFirst { it.cardKey() == target }
                    if (index > 0) grid.scrollToItem(index)
                    vm.resultFocused(target)
                }
                val open: (tv.citylink.app.data.api.dto.ContentDto) -> Unit = {
                    focus.clearFocus()
                    nav.openDetail(it, app, result.query, result.type)
                }
                FilmSearchAction(result.query, result.items, open, Modifier.padding(horizontal = 16.dp))
                PhoneGrid(result.items, { if (result.moreError == null) vm.loadMore() }, open, result.moreError,
                    vm::loadMore, grid, showLoadMore = result.next.isNotEmpty() && !result.loadingMore)
            }
        }
    }
}

@Composable
private fun SearchHistoryRows(
    rows: List<RecentSearchRow>, recent: RecentSearchesViewModel, open: (RecentSearchRow) -> Unit,
    repeat: (RecentSearchRow) -> Unit,
) {
    val app = LocalAppContainer.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Недавние", Modifier.weight(1f), color = Palette.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                PhoneIcon(Icons.Rounded.DeleteSweep, "Очистить историю", onClick = recent::clear)
            }
        }
        items(rows, key = { it.entry.key }) { row ->
            val entry = row.entry
            Row(Modifier.fillMaxWidth().clickable { open(row) }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(app.thumbUrl(entry.sourceSite, entry.imageHash), null,
                    Modifier.size(48.dp, 70.dp).clip(RoundedCornerShape(7.dp)).background(Palette.Card),
                    contentScale = ContentScale.Crop)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(entry.title, color = Palette.Text, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(if (row.resume != null) "Продолжить просмотр" else entry.query,
                        color = if (row.resume != null) PhoneGreen else Palette.TextDim, fontSize = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                PhoneIcon(Icons.Rounded.Search, "Повторить поиск ${entry.query}") { repeat(row) }
                PhoneIcon(Icons.Rounded.Close, "Убрать из истории", color = Palette.TextDim) { recent.remove(entry) }
            }
        }
    }
}
