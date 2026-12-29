package tv.citylink.app.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import tv.citylink.app.tv.TvChannel
import tv.citylink.app.tv.TvSchedule
import tv.citylink.app.ui.nav.TvWatch
import tv.citylink.app.ui.phone.*
import tv.citylink.app.ui.player.BufferingSpinner
import tv.citylink.app.ui.theme.Palette
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun PhoneTv(nav: NavHostController, entry: NavBackStackEntry) {
    val vm = tvViewModel(entry)
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(entry) {
        entry.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            vm.load()
            while (true) {
                now = Instant.now()
                vm.loadGuide()
                delay(20_000)
            }
        }
    }
    val channels = vm.channels
    if (channels.isEmpty()) {
        if (vm.failed) PhoneMessage("Не удалось загрузить каналы", "Повторить") { vm.load(force = true) }
        else Box(Modifier.fillMaxSize()) { BufferingSpinner() }
        return
    }
    val category = vm.category ?: channels.first().category
    val categories = remember(channels) { channels.map { it.category }.distinct().map { it to it } }
    val visible = remember(channels, category) { channels.filter { it.category == category } }
    val logos = rememberTvLogos()
    Column(Modifier.fillMaxSize()) {
        PhoneTabs(categories, category, vm::selectCategory)
        if (vm.failed) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Сохранённый список каналов", Modifier.weight(1f), color = Palette.TextDim, fontSize = 13.sp)
                PhoneIcon(Icons.Rounded.Refresh, "Обновить каналы") { vm.load(force = true) }
            }
        }
        key(category) {
            val scroll = rememberLazyListState(visible.indexOfFirst { it.url == vm.focusedUrl }.coerceAtLeast(0))
            var details by rememberSaveable { mutableStateOf<String?>(null) }
            LazyColumn(Modifier.fillMaxSize(), state = scroll, contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(visible, key = { it.url }) { channel ->
                    PhoneChannelRow(channel, logos, vm.guide?.schedule(channel, now), now,
                        vm.focusedUrl == channel.url, details == channel.url,
                        onExpand = { details = if (details == channel.url) null else channel.url },
                        onPlay = {
                            if (nav.currentBackStackEntry == entry) {
                                vm.selectChannel(channel)
                                nav.navigate(TvWatch(channel.category, channel.url))
                            }
                        })
                }
            }
        }
    }
}

// До касания самого канала запрашиваем только программу и логотипы.
@Composable
internal fun PhoneChannelRow(
    channel: TvChannel, logos: Set<String>, schedule: TvSchedule?, now: Instant, active: Boolean,
    expanded: Boolean, onExpand: () -> Unit, onPlay: () -> Unit,
) {
    val current = schedule?.current
    val next = schedule?.next
    val clock = remember { DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault()) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.Surface)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "Смотреть", onClick = onPlay)
                .padding(start = 12.dp, top = 14.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvChannelLogo(channel, logos, Modifier.size(44.dp).background(Palette.Card, RoundedCornerShape(10.dp)).padding(5.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(channel.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        color = if (active) PhoneGreen else Palette.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(current?.title ?: "Прямой эфир", fontSize = 13.sp, color = Palette.TextDim,
                        maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                    if (current != null) ProgressLine(current.elapsedFraction(now))
                }
            }
            if (current != null || next != null) {
                PhoneIcon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    "Программа канала ${channel.name}", onClick = onExpand)
            } else PhoneIcon(Icons.Rounded.PlayArrow, "Смотреть ${channel.name}", onClick = onPlay)
        }
        if (expanded) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                current?.let {
                    Text("Сейчас · ${clock.format(it.start)}–${clock.format(it.end)}", color = PhoneGreen, fontSize = 14.sp)
                    it.description?.let { info -> Text(info, color = Palette.TextDim, fontSize = 14.sp) }
                }
                next?.let {
                    Text("Далее в ${clock.format(it.start)} · ${it.title}", color = Palette.Text, fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
internal fun PhoneLivePlayer(vm: TvWatchViewModel, close: () -> Unit) {
    var controls by remember { mutableStateOf(true) }
    var list by rememberSaveable { mutableStateOf(false) }
    val channel = vm.channel
    val error = vm.error
    LaunchedEffect(channel.url, controls, vm.buffering, error, list) {
        if (controls && !vm.buffering && error == null && !list) {
            delay(3500)
            controls = false
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = vm.engine::createView, update = vm.engine::attachView,
            onRelease = vm.engine::detachView, modifier = Modifier.fillMaxSize())
        Box(Modifier.matchParentSize().clickable { controls = !controls })
        if (controls || error != null || vm.buffering) {
            Row(Modifier.fillMaxWidth().background(Color.Black.copy(.70f)).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                PhoneIcon(Icons.AutoMirrored.Filled.ArrowBack, "К каналам", onClick = close)
                Text(channel.name, Modifier.weight(1f), color = Color.White, fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                PhoneIcon(Icons.Rounded.SkipPrevious, "Предыдущий канал") { controls = true; vm.step(-1) }
                PhoneIcon(Icons.AutoMirrored.Rounded.FormatListBulleted, "Список каналов") { list = true }
                PhoneIcon(Icons.Rounded.SkipNext, "Следующий канал") { controls = true; vm.step(1) }
            }
        }
        if (error != null) PhoneMessage(error, "Повторить", vm::play)
        else if (vm.buffering) BufferingSpinner()
    }
    if (list) {
        Dialog(onDismissRequest = { list = false }) {
            Column(Modifier.fillMaxWidth().fillMaxHeight(.90f).background(Palette.Surface, RoundedCornerShape(18.dp)).padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(channel.category, Modifier.weight(1f), color = Palette.Text, fontSize = 17.sp)
                    PhoneIcon(Icons.Rounded.Close, "Закрыть") { list = false }
                }
                LazyColumn(state = rememberLazyListState(vm.channels.indexOf(channel).coerceAtLeast(0)),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(vm.channels, key = { it.url }) { item ->
                        PhoneButton(item.name, Modifier.fillMaxWidth(), active = item == channel) {
                            vm.select(item)
                            controls = true
                            list = false
                        }
                    }
                }
            }
        }
    }
}
