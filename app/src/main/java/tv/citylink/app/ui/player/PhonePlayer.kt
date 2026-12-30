package tv.citylink.app.ui.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Rational
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import tv.citylink.app.ui.detail.formatTime
import tv.citylink.app.ui.phone.MovieWindow
import tv.citylink.app.ui.phone.PhoneGreen
import tv.citylink.app.ui.phone.PhoneIcon
import tv.citylink.app.ui.phone.ProgressLine
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class Gesture { SEEK, BRIGHTNESS, VOLUME }

@Composable
internal fun PhonePlayer(
    state: PlayerUiState,
    vm: PlayerViewModel,
    player: Player,
    movie: MovieWindow,
    locked: Boolean,
    setLocked: (Boolean) -> Unit,
) {
    val activity = LocalContext.current as Activity
    val window = activity.window
    val originalBrightness = remember(window) { window.attributes.screenBrightness }
    DisposableEffect(window) {
        onDispose { window.attributes = window.attributes.apply { screenBrightness = originalBrightness } }
    }
    // Меняем яркость только у этого окна, громкость — только у плеера.
    var volume by rememberSaveable { mutableFloatStateOf(player.volume) }
    LaunchedEffect(player) { player.volume = volume }

    var showLock by remember { mutableIntStateOf(0) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var feedbackVersion by remember { mutableIntStateOf(0) }
    val current by rememberUpdatedState(state)
    LaunchedEffect(feedbackVersion) {
        if (feedbackVersion > 0) {
            delay(850)
            feedback = null
        }
    }
    LaunchedEffect(showLock) {
        if (showLock > 0) {
            delay(2400)
            showLock = 0
        }
    }
    fun unlock() {
        setLocked(false)
        if (!state.controlsVisible) vm.onVideoTap()
    }
    BackHandler(locked && !state.modalVisible) { unlock() }
    if (state.modalVisible) return
    Box(Modifier.fillMaxSize()) {
        if (state.buffering) BufferingSpinner()
        if (locked) {
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { showLock++ } })
            if (showLock > 0) {
                PhoneIcon(Icons.Rounded.Lock, "Разблокировать",
                    Modifier.align(Alignment.TopEnd).padding(14.dp).background(Color.Black.copy(.72f), CircleShape),
                    onClick = ::unlock)
            }
            return@Box
        }

        Box(Modifier.fillMaxSize()
            .pointerInput(vm) {
                detectTapGestures(
                    onTap = { vm.onVideoTap() },
                    onDoubleTap = { point ->
                        val side = point.x / size.width
                        if (side in .35f..0.65f) vm.onVideoTap()
                        else if (current.durationMs > 0) {
                            vm.phoneSkip(side > .5f)
                            feedback = if (side > .5f) "+10 сек." else "−10 сек."
                            feedbackVersion++
                        }
                    },
                )
            }
            .pointerInput(vm, player) {
                var gesture: Gesture? = null
                var left = false
                var startValue = 0f
                var distance = 0f
                fun end(commit: Boolean) {
                    if (gesture == Gesture.SEEK) vm.onTouchSeekEnd(commit)
                    gesture = null
                }
                try {
                    detectDragGestures(
                        onDragStart = { left = it.x < size.width / 2f; distance = 0f },
                        onDragEnd = { end(true) },
                        onDragCancel = { end(false) },
                    ) { change, delta ->
                        change.consume()
                        if (gesture == null) {
                            gesture = when {
                                abs(delta.x) >= abs(delta.y) -> Gesture.SEEK
                                left -> Gesture.BRIGHTNESS
                                else -> Gesture.VOLUME
                            }
                            startValue = when (gesture) {
                                Gesture.SEEK -> {
                                    if (!current.controlsVisible) vm.onVideoTap()
                                    val pos = player.currentPosition / current.durationMs.coerceAtLeast(1).toFloat()
                                    vm.onTouchSeekStart(pos)
                                    pos
                                }
                                Gesture.BRIGHTNESS -> window.attributes.screenBrightness.takeIf { it >= 0f }
                                    ?: (Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f)
                                else -> volume
                            }
                        }
                        if (gesture == Gesture.SEEK) {
                            distance += delta.x
                            val scale = (120_000f / current.durationMs.coerceAtLeast(1)).coerceAtMost(1f)
                            vm.onTouchSeekMove(startValue + distance * scale / size.width)
                        } else {
                            distance -= delta.y
                            val fraction = (startValue + distance / size.height).coerceIn(0f, 1f)
                            if (gesture == Gesture.BRIGHTNESS) {
                                window.attributes = window.attributes.apply { screenBrightness = fraction.coerceAtLeast(.02f) }
                                feedback = "Яркость · ${(fraction * 100).roundToInt()}%"
                            } else {
                                volume = fraction
                                player.volume = fraction
                                feedback = "Громкость · ${(fraction * 100).roundToInt()}%"
                            }
                            feedbackVersion++
                        }
                    }
                } finally {
                    end(false)
                }
            })

        if (state.controlsVisible) {
            PhoneHud(state, vm, activity, movie) {
                setLocked(true)
                showLock++
                vm.onVideoTap()
            }
        } else state.skipButton?.let { SkipPill(it, vm::onSkipTap, touchLayout = true) }
        feedback?.let {
            Text(it, Modifier.align(Alignment.Center).background(Color.Black.copy(.8f), RoundedCornerShape(12.dp))
                .padding(12.dp), color = Color.White, fontSize = 16.sp)
        }
    }
}

@Composable
private fun PhoneHud(state: PlayerUiState, vm: PlayerViewModel, activity: Activity, movie: MovieWindow, lock: () -> Unit) {
    val inline = !movie.fullscreen
    val canPip = remember(activity) {
        activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
        0f to Color.Black.copy(.78f), .36f to Color.Black.copy(.17f),
        .60f to Color.Black.copy(.17f), 1f to Color.Black.copy(.84f),
    )).padding(horizontal = if (inline) 4.dp else 12.dp, vertical = if (inline) 0.dp else 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            PhoneIcon(Icons.AutoMirrored.Filled.ArrowBack, if (inline) "Выйти из плеера" else "Вернуться к описанию",
                onClick = if (inline) vm::onExitTap else movie.toggle)
            if (inline) {
                Spacer(Modifier.weight(1f))
                Box(Modifier.height(48.dp).widthIn(min = 48.dp, max = 62.dp).clickable(role = Role.Button) {
                    vm.onControlTap(PlayerButton.SPEED)
                }, contentAlignment = Alignment.Center) {
                    Text(state.speedLabel + "×", color = Color.White, fontSize = 14.sp, maxLines = 1)
                }
                PhoneIcon(Icons.AutoMirrored.Rounded.VolumeUp, if (state.mono) "Отключить моно" else "Включить моно",
                    color = if (state.mono) PhoneGreen else Color.White) { vm.onControlTap(PlayerButton.MONO) }
            } else Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                Text(state.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (state.subtitle.isNotBlank()) Text(state.subtitle, color = Color.White, fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (state.isSeries) PhoneIcon(Icons.Rounded.ContentCut, "Разметка заставки", onClick = vm::onMarkTap)
            if (canPip) PhoneIcon(Icons.Rounded.PictureInPictureAlt, "Картинка в картинке") {
                val params = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()
                if (!runCatching { activity.enterPictureInPictureMode(params) }.getOrDefault(false)) {
                    Toast.makeText(activity, "Маленькое окно недоступно. Проверьте разрешение в настройках Android.", Toast.LENGTH_SHORT).show()
                }
            }
            PhoneIcon(Icons.Rounded.LockOpen, "Заблокировать экран", onClick = lock)
        }
        if (state.seekTarget == null) {
            Row(Modifier.align(Alignment.Center).padding(bottom = if (inline) 0.dp else 18.dp),
                horizontalArrangement = Arrangement.spacedBy(if (inline) 6.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (PlayerButton.PREV !in state.buttons && PlayerButton.NEXT in state.buttons) Spacer(Modifier.size(48.dp))
                if (PlayerButton.PREV in state.buttons) PhoneIcon(Icons.Rounded.SkipPrevious, "Предыдущая серия") {
                    vm.onControlTap(PlayerButton.PREV)
                }
                PhoneIcon(Icons.Rounded.Replay10, "Назад на 10 секунд") { vm.phoneSkip(false) }
                Box(Modifier.size(if (inline) 52.dp else 62.dp).clip(CircleShape).background(Color.White).clickable(role = Role.Button) {
                    vm.onControlTap(PlayerButton.PLAY_PAUSE)
                }, contentAlignment = Alignment.Center) {
                    Icon(if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (state.playing) "Пауза" else "Воспроизвести", Modifier.size(38.dp), tint = Color.Black)
                }
                PhoneIcon(Icons.Rounded.Forward10, "Вперёд на 10 секунд") { vm.phoneSkip(true) }
                if (PlayerButton.NEXT in state.buttons) PhoneIcon(Icons.Rounded.SkipNext, "Следующая серия") {
                    vm.onControlTap(PlayerButton.NEXT)
                }
                if (PlayerButton.PREV in state.buttons && PlayerButton.NEXT !in state.buttons) Spacer(Modifier.size(48.dp))
            }
        } else {
            val delta = (state.seekTarget - state.positionMs) / 1000
            Text((if (delta >= 0) "+" else "−") + formatTime(abs(delta).toInt()),
                Modifier.align(Alignment.Center).background(Color.Black.copy(.7f), RoundedCornerShape(12.dp))
                    .padding(14.dp), color = Color.White, fontSize = 22.sp)
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = if (inline) 6.dp else 10.dp)) {
            val time = state.seekTarget ?: state.positionMs
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(formatTime((time / 1000).toInt()), fontSize = 14.sp, color = Color.White)
                Box(Modifier.weight(1f).padding(horizontal = 12.dp).height(46.dp).playerScrub(vm),
                    contentAlignment = Alignment.CenterStart) {
                    ProgressLine(time / state.durationMs.coerceAtLeast(1).toFloat())
                }
                Text(formatTime((state.durationMs / 1000).coerceAtLeast(0).toInt()), fontSize = 14.sp, color = Color.White)
                PhoneIcon(if (inline) Icons.Rounded.Fullscreen else Icons.Rounded.FullscreenExit,
                    if (inline) "На весь экран" else "Выйти из полноэкранного режима", onClick = movie.toggle)
            }
            if (!inline) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
                for (button in state.buttons) {
                    val title = when (button) {
                        PlayerButton.EPISODES -> "Серии"
                        PlayerButton.MONO -> if (state.mono) "Моно включено" else "Моно"
                        PlayerButton.SPEED -> state.speedLabel + "×"
                        else -> continue
                    }
                    Box(Modifier.height(48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) {
                        vm.onControlTap(button)
                    }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                        Text(title, color = if (button == PlayerButton.MONO && state.mono) PhoneGreen else Color.White,
                            fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    }
                }
            }
        }
    }
}
