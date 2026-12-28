package tv.citylink.app.ui.search

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.components.ContentGrid
import tv.citylink.app.ui.components.EmptyState
import tv.citylink.app.ui.components.ErrorState
import tv.citylink.app.ui.components.FilterChip
import tv.citylink.app.ui.components.OnScreenKeyboard
import tv.citylink.app.ui.components.PageRetry
import tv.citylink.app.ui.components.SkeletonBox
import tv.citylink.app.ui.components.cardKey
import tv.citylink.app.ui.components.isTelevision
import tv.citylink.app.ui.components.onTouchClick
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.films.FilmSearchAction
import tv.citylink.app.ui.nav.Detail
import tv.citylink.app.ui.nav.Player
import tv.citylink.app.ui.nav.openDetail
import tv.citylink.app.ui.theme.Insets
import tv.citylink.app.ui.theme.Palette

private const val QUERY_HINT = "Название фильма или сериала…"
private val queryShape = RoundedCornerShape(10.dp)

@Composable
fun SearchScreen(nav: NavHostController) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        SearchLayout(nav, maxWidth)
    }
}

@Composable
private fun SearchLayout(nav: NavHostController, screenWidth: Dp) {
    val container = LocalAppContainer.current
    val vm = viewModel { SearchViewModel(container.search) }
    val query by vm.query.collectAsStateWithLifecycle()
    val type by vm.type.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val keyFocus = remember { FocusRequester() }
    val historyFocus = remember { FocusRequester() }
    val filterFocus = remember { FocusRequester() }
    var pendingFocus by remember { mutableStateOf(vm.lastFocusKey) }
    val television = isTelevision()
    val recents = if (television) viewModel {
        RecentSearchesViewModel(container.settings.searchHistory, container.watch)
    } else null
    val recentRows = recents?.rows?.collectAsStateWithLifecycle(initialValue = null)?.value
    val returnToRecent = remember { vm.lastRecentKey }
    val focusManager = LocalFocusManager.current
    val inputModeManager = LocalInputModeManager.current
    val softwareKeyboard = LocalSoftwareKeyboardController.current
    var editorFocused by remember { mutableStateOf(false) }
    var showRemoteKeyboard by rememberSaveable { mutableStateOf(false) }

    val context = LocalContext.current
    val voiceIntent = remember {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
    }
    val voiceAvailable = remember { voiceIntent.resolveActivity(context.packageManager) != null }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(vm::setQuery)
        }
    }
    val launchVoice = if (voiceAvailable) { { voice.launch(voiceIntent) } } else null
    // В 1080p при 320 dpi после фиксированной клавиатуры оставалось 192 dp на всю выдачу.
    val keyboardWidth = if (television) minOf(578.dp, screenWidth * 0.46f) else 578.dp
    val keyboard: @Composable (Modifier) -> Unit = { modifier ->
        OnScreenKeyboard(
            onChar = vm::input,
            onBackspace = { vm.backspace() },
            onClear = vm::clear,
            onVoice = launchVoice,
            firstKeyFocus = keyFocus,
            widthScale = keyboardWidth / 578.dp,
            modifier = modifier,
            historyFocus = historyFocus.takeUnless { recentRows.isNullOrEmpty() },
        )
    }

    LaunchedEffect(television) {
        if (pendingFocus == null && returnToRecent == null) {
            when {
                television -> keyFocus.requestFocusWhenReady()
                inputModeManager.inputMode == InputMode.Keyboard -> filterFocus.requestFocusWhenReady()
            }
        }
    }
    LaunchedEffect(showRemoteKeyboard) {
        if (!television && showRemoteKeyboard) {
            keyFocus.requestFocusWhenReady()
        }
    }

    val endPadding = if (television) Insets.Horizontal else 0.dp

    Row(
        Modifier.fillMaxSize()
            .padding(
                start = if (television) Insets.Horizontal else 20.dp,
                end = if (television) 0.dp else 20.dp,
                top = if (television) Insets.Vertical + 8.dp else 16.dp,
            )
            .onPreviewKeyEvent { e ->
                // Физическая клавиатура: буквы/цифры/пробел — в запрос, Backspace — стереть
                if ((!television && editorFocused) || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (e.key == Key.Backspace) {
                    if (!vm.backspace()) nav.popBackStack()
                    return@onPreviewKeyEvent true
                }
                val cp = e.utf16CodePoint
                if (cp >= 32 && Character.isLetterOrDigit(cp) || cp == ' '.code) {
                    vm.input(cp.toChar()); true
                } else false
            },
    ) {
        if (television) {
            Column(Modifier.width(keyboardWidth)) {
                Box(queryBackground(Modifier.fillMaxWidth()), contentAlignment = Alignment.CenterStart) {
                    Text(
                        if (query.isNotEmpty()) "$query▏" else if (keyboardWidth < 455.dp) "Название…" else QUERY_HINT,
                        style = if (keyboardWidth < 455.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                        color = if (query.isEmpty()) Palette.TextDim else Palette.Text,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.height(18.dp))
                keyboard(Modifier)
                if (recentRows != null) {
                    RecentSearches(
                        rows = recentRows,
                        firstFocus = historyFocus,
                        keyboardFocus = keyFocus,
                        restoreKey = returnToRecent,
                        thumb = { container.thumbUrl(it.sourceSite, it.imageHash) },
                        onOpen = { row ->
                            val item = row.entry
                            vm.recentOpened(item)
                            if (row.resume != null) {
                                recents.resume(item)
                                nav.navigate(Player(item.contentId, row.resume.episodeId))
                            } else {
                                nav.navigate(Detail(id = item.contentId, searchQuery = item.query, searchType = item.type))
                            }
                        },
                        onRepeat = { pendingFocus = null; vm.repeatSearch(it) },
                        onRemove = recents::remove,
                        onClear = recents::clear,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.width(if (screenWidth < 1080.dp) 20.dp else 32.dp))
        }
        BoxWithConstraints(Modifier.weight(1f)) {
            val columns = ((maxWidth - endPadding + 24.dp) / (120.dp + 24.dp)).toInt().coerceIn(2, 5)
            Column(Modifier.fillMaxSize()) {
                if (!television) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicTextField(
                            value = query,
                            onValueChange = vm::setQuery,
                            modifier = queryBackground(Modifier.weight(1f)).onFocusChanged { focus ->
                                editorFocused = focus.isFocused
                                if (focus.isFocused) showRemoteKeyboard = false
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.headlineSmall.copy(color = Palette.Text),
                            cursorBrush = SolidColor(Palette.Text),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                softwareKeyboard?.hide()
                                focusManager.clearFocus()
                            }),
                            decorationBox = { input ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (query.isEmpty()) {
                                        Text(
                                            QUERY_HINT,
                                            style = MaterialTheme.typography.headlineSmall,
                                            color = Palette.TextDim,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    input()
                                }
                            },
                        )
                        val toggleKeyboard = {
                            if (editorFocused) focusManager.clearFocus()
                            showRemoteKeyboard = !showRemoteKeyboard
                        }
                        IconButton(
                            onClick = toggleKeyboard,
                            modifier = Modifier.size(56.dp).onTouchClick(toggleKeyboard),
                        ) {
                            Icon(Icons.Filled.Keyboard, if (showRemoteKeyboard) "Скрыть клавиатуру для пульта" else "Клавиатура для пульта")
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    if (showRemoteKeyboard) {
                        keyboard(Modifier.horizontalScroll(rememberScrollState()))
                        Spacer(Modifier.height(12.dp))
                    }
                }
                LazyRow(
                    Modifier.focusRestorer(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(end = endPadding),
                ) {
                    items(SEARCH_TYPES, key = { it.first }) { (value, label) ->
                        FilterChip(
                            label,
                            selected = value == type,
                            onClick = { vm.setType(value) },
                            modifier = if (!television && value.isEmpty()) Modifier.focusRequester(filterFocus) else Modifier,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                when (val r = results) {
                    SearchUiState.Idle -> EmptyState(
                        "Начните вводить название",
                        if (television) "Минимум 2 символа. Можно печатать с пульта-клавиатуры." else "Минимум 2 символа.",
                    )
                    SearchUiState.Loading -> Row(
                        Modifier.padding(top = 24.dp, end = endPadding),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                    ) {
                        repeat(columns) { SkeletonBox(Modifier.weight(1f).aspectRatio(2f / 3f)) }
                    }
                    SearchUiState.Empty -> EmptyState("Ничего не найдено", "Попробуйте другое название или тип")
                    is SearchUiState.Error -> ErrorState(r.message, onRetry = vm::retry)
                    is SearchUiState.Results -> key(r.query, r.type) {
                        val grid = rememberLazyGridState()
                        val target = pendingFocus ?: r.focusKey
                        LaunchedEffect(target) {
                            if (target != null && grid.layoutInfo.visibleItemsInfo.none { it.key == target }) {
                                val index = r.items.distinctBy { it.cardKey() }.indexOfFirst { it.cardKey() == target }
                                if (index >= 0) grid.scrollToItem(index)
                            }
                        }
                        if (r.moreError != null) {
                            PageRetry(
                                r.moreError,
                                onRetry = {
                                    pendingFocus = vm.lastFocusKey
                                    vm.loadMore()
                                },
                                modifier = Modifier.padding(end = endPadding),
                            )
                        }
                        FilmSearchAction(
                            r.query, r.items,
                            onOpen = {
                                if (television) nav.openDetail(it, container, r.query, r.type)
                                else nav.openDetail(it, container)
                            },
                            modifier = Modifier.padding(end = endPadding),
                        )
                        ContentGrid(
                            items = r.items,
                            state = grid,
                            columns = columns,
                            onItemClick = {
                                if (television) nav.openDetail(it, container, r.query, r.type)
                                else nav.openDetail(it, container)
                            },
                            onItemFocus = { vm.resultFocused(it.cardKey()); pendingFocus = null },
                            onNearEnd = { if (r.moreError == null) vm.loadMore() },
                            focusKey = target,
                            contentPadding = PaddingValues(end = endPadding, top = 12.dp, bottom = 40.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun queryBackground(modifier: Modifier): Modifier = modifier
    .height(56.dp)
    .background(Palette.Surface, queryShape)
    .padding(horizontal = 18.dp)
