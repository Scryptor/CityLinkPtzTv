package tv.citylink.app.update

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.citylink.app.BuildConfig
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.theme.Palette

/** Один экземпляр на Activity — общий для баннера и экрана настроек. */
@Composable
fun rememberUpdateViewModel(): UpdateViewModel {
    val container = LocalAppContainer.current
    val activity = LocalContext.current as ComponentActivity
    val context = activity.applicationContext
    return viewModel(viewModelStoreOwner = activity) {
        UpdateViewModel(
            repo = requireNotNull(container.updates) { "self-update disabled" },
            currentVersion = BuildConfig.VERSION_CODE,
            now = System::currentTimeMillis,
            lastCheck = { container.settings.current().lastUpdateCheck },
            setLastCheck = { t -> container.settings.update { it.copy(lastUpdateCheck = t) } },
            cacheDir = context.cacheDir,
            install = { ApkInstaller.install(context, it) },
        )
    }
}

/** Ненавязчивый баннер (без фокуса): где обновиться — в Настройках. */
@Composable
fun BoxScope.UpdateBanner(vm: UpdateViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val v = (state as? UpdateState.Available)?.version ?: return
    Text(
        "Доступна версия ${v.versionName} — Настройки → Версия",
        style = MaterialTheme.typography.labelLarge,
        color = Color.White,
        modifier = Modifier.align(Alignment.TopEnd).padding(top = 16.dp, end = 24.dp)
            .background(Palette.AccentDim, RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/** Кнопка в строке «Версия» экрана настроек. */
@Composable
fun UpdateControls(vm: UpdateViewModel = rememberUpdateViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    // Одна и та же кнопка во всех состояниях (меняются текст и действие):
    // разные ветки when — разные composable, и фокус терялся при смене состояния
    val (text, action) = when (val s = state) {
        is UpdateState.Available -> "Установить ${s.version.versionName}" to vm::download
        is UpdateState.Downloading -> "Загрузка… ${(s.progress * 100).toInt()}%" to {}
        UpdateState.Checking -> "Проверка…" to {}
        UpdateState.UpToDate -> "Актуальная версия ✓" to vm::checkNow
        is UpdateState.Error -> "Ошибка: ${s.message} — повторить" to vm::checkNow
        UpdateState.Idle -> "Проверить обновление" to vm::checkNow
    }
    ActionButton(text, onClick = action, primary = state is UpdateState.Available)
}
