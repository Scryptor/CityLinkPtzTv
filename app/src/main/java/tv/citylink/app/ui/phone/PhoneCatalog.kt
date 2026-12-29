package tv.citylink.app.ui.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import tv.citylink.app.data.CatalogFilter
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.catalog.*
import tv.citylink.app.ui.nav.openDetail
import tv.citylink.app.ui.theme.Palette
import java.time.Year

@Composable
internal fun PhoneCatalog(nav: NavHostController) {
    val app = LocalAppContainer.current
    val vm = viewModel { CatalogViewModel(app.catalog) }
    val state by vm.state.collectAsStateWithLifecycle()
    val connected by app.networkAvailable.collectAsStateWithLifecycle()
    LaunchedEffect(connected, state.loading) {
        if (!connected && state.loading) vm.onNetworkLost()
    }
    val filter by vm.filter.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        PhoneTabs(CatalogFilters.TYPES, filter.type) { type -> vm.update { it.copy(type = type) } }
        val summary = listOfNotNull(
            filter.section.label,
            state.total?.let { countLabel(it, filter.type) },
        ).joinToString(" · ")
        CatalogToolbar(summary, state.activeCount, vm::togglePanel)
        when {
            state.items.isNotEmpty() -> key(filter) {
                PhoneGrid(state.items, vm::loadMore, { nav.openDetail(it, app) }, state.error,
                    vm::retry, showLoadMore = !state.loading && !state.endReached)
            }
            state.loading -> PhoneLoading()
            state.error != null -> PhoneMessage(state.error.orEmpty(), "Повторить", vm::retry)
            else -> PhoneMessage("Ничего не найдено", "Изменить фильтры", vm::togglePanel)
        }
    }
    if (state.panelOpen) PhoneFilters(vm, state, filter)
}

@Composable
internal fun CatalogToolbar(summary: String, count: Int, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(summary, Modifier.weight(1f), color = Palette.TextDim, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        PhoneButton(if (count == 0) "Фильтры" else "Фильтры · $count", icon = Icons.Rounded.Tune,
            active = count > 0, onClick = open)
    }
}

@Composable
private fun PhoneFilters(vm: CatalogViewModel, state: CatalogUiState, filter: CatalogFilter) {
    var page by rememberSaveable { mutableStateOf<Field?>(null) }
    val field = page
    val back = { if (field == null) vm.closePanel() else page = null }
    Dialog(onDismissRequest = back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Palette.Bg).imePadding()) {
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                PhoneIcon(if (field == null) Icons.Rounded.Close else Icons.AutoMirrored.Filled.ArrowBack, "Назад", onClick = back)
                Text(field?.label ?: "Фильтры", Modifier.weight(1f), fontSize = 21.sp, fontWeight = FontWeight.Bold,
                    color = Palette.Text)
                if (field == null) PhoneIcon(Icons.Rounded.RestartAlt, "Сбросить фильтры", color = PhoneGreen, onClick = vm::resetFilters)
            }
            if (field == Field.GENRES) {
                Text("Нажимайте на жанр, чтобы включить, исключить или снять выбор.",
                    Modifier.padding(16.dp, 8.dp), fontSize = 14.sp, color = Palette.TextDim)
            }
            key(field) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                    when (field) {
                        null -> for (row in filter.fields(vm.hasSections).filter { it != Field.RESET }) {
                            Row(Modifier.fillMaxWidth().clickable { page = row }.padding(8.dp, 11.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(row.label, fontSize = 16.sp, color = Palette.Text)
                                    Text(filter.summary(row, state.genres).orEmpty(), fontSize = 14.sp,
                                        color = if (filter.isFiltered(row)) PhoneGreen else Palette.TextDim)
                                }
                                Icon(Icons.Rounded.ChevronRight, null, tint = Palette.TextDim)
                            }
                        }
                        Field.YEAR, Field.RATING -> PhoneBounds(field, filter) { bounds ->
                            vm.update {
                                if (field == Field.YEAR) it.copy(yearFrom = bounds.from, yearTo = bounds.to)
                                else it.copy(kpFrom = bounds.from.toDouble(), kpTo = bounds.to.toDouble())
                            }
                            back()
                        }
                        else -> FilterOptions(vm, field, filter, state.genres, 54.dp, back)
                    }
                }
            }
            if (field?.range != true) {
                val count = state.total?.let { " · " + countLabel(it, filter.type) }.orEmpty()
                PhoneButton(if (field != null) "Готово" else "Показать$count",
                    Modifier.fillMaxWidth().padding(16.dp), primary = true, onClick = back)
            }
        }
    }
}

@Composable
private fun PhoneBounds(field: Field, filter: CatalogFilter, apply: (Bounds) -> Unit) {
    val years = field == Field.YEAR
    val limits = if (years) 1900..Year.now().value else 1..10
    val range = filter.bounds(field)
    var from by rememberSaveable { mutableStateOf(range.from.takeIf { it > 0 }?.toString().orEmpty()) }
    var to by rememberSaveable { mutableStateOf(range.to.takeIf { it > 0 }?.toString().orEmpty()) }
    val valid = (from.isEmpty() || from.toIntOrNull() in limits) && (to.isEmpty() || to.toIntOrNull() in limits) &&
        (from.isEmpty() || to.isEmpty() || (from.toIntOrNull() ?: 0) <= (to.toIntOrNull() ?: 0))
    Column(Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val digits = if (years) 4 else 2
            NumberField("От", from, Modifier.weight(1f), digits) { from = it }
            NumberField("До", to, Modifier.weight(1f), digits) { to = it }
        }
        Text("Укажите границы от ${limits.first} до ${limits.last}. Ненужное поле оставьте пустым.",
            fontSize = 14.sp, color = if (valid) Palette.TextDim else Palette.Danger)
        if (valid) PhoneButton("Применить", Modifier.fillMaxWidth(), primary = true) {
            apply(Bounds(from.toIntOrNull() ?: 0, to.toIntOrNull() ?: 0))
        }
        PhoneButton("Сбросить", Modifier.fillMaxWidth()) { apply(Bounds()) }
    }
}

@Composable
internal fun NumberField(label: String, value: String, modifier: Modifier, digits: Int, change: (String) -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, color = Palette.TextDim, fontSize = 14.sp)
        BasicTextField(value, { if (it.length <= digits && it.all(Char::isDigit)) change(it) },
            Modifier.fillMaxWidth().semantics { contentDescription = label }.background(Palette.Card, RoundedCornerShape(14.dp))
                .padding(15.dp), singleLine = true, textStyle = TextStyle(color = Palette.Text, fontSize = 20.sp),
            cursorBrush = SolidColor(PhoneGreen), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
    }
}
