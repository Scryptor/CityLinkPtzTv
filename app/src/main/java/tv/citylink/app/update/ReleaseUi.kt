package tv.citylink.app.update

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.citylink.app.BuildConfig
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.phone.LocalPhone
import tv.citylink.app.ui.phone.StackOnPhone
import tv.citylink.app.ui.theme.Palette

@Composable
private fun releaseViewModel(): ReleaseViewModel {
    val container = LocalAppContainer.current
    val activity = LocalContext.current as ComponentActivity
    val app = activity.applicationContext
    return viewModel(viewModelStoreOwner = activity) {
        ReleaseViewModel(requireNotNull(container.githubUpdates), container.settings::current) {
            ApkInstaller.commit(app, it)
        }
    }
}

/** Не открываем диалог поверх плеера, ТВ, камер или системного экрана разрешений. */
@Composable
internal fun ReleaseHost(allowPrompt: Boolean) {
    val vm = releaseViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val context = LocalContext.current
    LaunchedEffect(vm) { vm.checkOnStart() }
    val failure = state as? ReleaseState.Error
    LaunchedEffect(failure) {
        if (failure?.fromDialog == true && allowPrompt && lifecycle == Lifecycle.State.RESUMED) {
            Toast.makeText(context, failure.message, Toast.LENGTH_LONG).show()
        }
    }

    fun permissionHint() {
        Toast.makeText(context, "Разрешите установку из CityLinkTV Local в настройках Android", Toast.LENGTH_LONG).show()
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (context.packageManager.canRequestPackageInstalls()) {
            if (allowPrompt) vm.install()
        } else permissionHint()
    }
    val offer = state as? ReleaseState.Offer ?: return
    if (!allowPrompt || !offer.prompt || lifecycle != Lifecycle.State.RESUMED) return

    val needsPermission = offer.ready && !context.packageManager.canRequestPackageInstalls()
    ReleaseDialog(offer, onLater = vm::later, needsPermission = needsPermission) {
        when {
            !offer.ready -> vm.download()
            !needsPermission -> vm.install()
            else -> {
                try {
                    permission.launch(ApkInstaller.permissionIntent(context))
                } catch (_: ActivityNotFoundException) {
                    // Некоторые ТВ-прошивки открывают только общий экран безопасности.
                    runCatching { permission.launch(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
                    permissionHint()
                } catch (_: SecurityException) {
                    permissionHint()
                }
            }
        }
    }
}

@Composable
internal fun ReleaseDialog(
    offer: ReleaseState.Offer,
    onLater: () -> Unit,
    needsPermission: Boolean = false,
    onAction: () -> Unit,
) {
    val phone = LocalPhone.current
    val release = offer.release
    val later = remember { FocusRequester() }
    val busy = offer.progress != null || offer.installing
    val action = when {
        offer.installing -> "Подготовка…"
        offer.progress != null -> "Загрузка ${offer.progress}%"
        offer.ready -> "Установить"
        else -> "Скачать"
    }
    Dialog(
        onDismissRequest = { if (!offer.installing) onLater() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        LaunchedEffect(offer.ready) { later.requestFocusWhenReady() }
        Column(
            Modifier.padding(if (phone) 14.dp else 24.dp).widthIn(max = 540.dp).fillMaxWidth()
                .background(Palette.Surface, RoundedCornerShape(20.dp)).padding(if (phone) 16.dp else 26.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    if (offer.ready) "Обновление готово" else "Доступно обновление",
                    style = MaterialTheme.typography.headlineSmall, color = Palette.Text,
                )
                Text(
                    "CityLinkTV Local  ${BuildConfig.VERSION_NAME} → ${release.version}  ·  ${(release.size + 524288) / 1048576} МБ",
                    style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim,
                )
            }
            if (release.notes.isNotBlank()) {
                Text(
                    release.notes, modifier = Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.bodyLarge, color = Palette.Text,
                    maxLines = 6, overflow = TextOverflow.Ellipsis,
                )
            }
            if (needsPermission) {
                Text(
                    "На следующем экране разрешите установку из CityLinkTV Local и нажмите «Назад».",
                    style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim,
                )
            }
            StackOnPhone(16.dp) {
                ActionButton("Позже", { if (!offer.installing) onLater() }, Modifier.focusRequester(later))
                ActionButton(action, { if (!busy) onAction() }, primary = !busy)
            }
        }
    }
}

@Composable
internal fun ReleaseControls() {
    val vm = releaseViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val offer = state as? ReleaseState.Offer
    val label = when (val s = state) {
        ReleaseState.Idle -> "Проверить обновления"
        ReleaseState.Checking -> "Проверка…"
        ReleaseState.Current -> "Версия актуальна ✓"
        is ReleaseState.Error -> "Повторить проверку"
        is ReleaseState.Offer -> when {
            s.installing -> "Подготовка…"
            s.progress != null -> "Загрузка ${s.progress}%"
            s.ready -> "Установить ${s.release.version}"
            else -> "Скачать ${s.release.version}"
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ActionButton(label, primary = offer != null, onClick = {
            if (offer != null) vm.showOffer() else vm.checkNow()
        })
        (state as? ReleaseState.Error)?.let {
            Text(it.message, color = Palette.TextDim, style = MaterialTheme.typography.bodySmall)
        }
    }
}
