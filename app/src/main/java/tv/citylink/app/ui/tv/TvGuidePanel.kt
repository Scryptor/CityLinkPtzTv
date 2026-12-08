package tv.citylink.app.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.citylink.app.tv.TvChannel
import tv.citylink.app.tv.TvProgramme
import tv.citylink.app.tv.TvSchedule
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun TvGuidePanel(
    channel: TvChannel,
    logos: Set<String>,
    schedule: TvSchedule?,
    loading: Boolean,
    now: Instant,
    previewEnabled: Boolean,
    active: Boolean,
    onTogglePreview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TvChannelLogo(
                channel, logos,
                Modifier.size(44.dp).background(TvColors.Card, RoundedCornerShape(10.dp)).padding(5.dp),
            )
            Text(
                channel.name, style = MaterialTheme.typography.headlineMedium, color = TvColors.Text,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        TvPreviewSet(channel.url, previewEnabled, active, onTogglePreview)

        val current = schedule?.current
        val next = schedule?.next
        if (current == null && next == null) {
            Text(
                if (loading) "Загружаем телепрограмму…" else "Расписание недоступно",
                color = TvColors.Muted,
            )
        }
        current?.let {
            ProgrammeLine(it, current = true)
            TvProgress(it.elapsedFraction(now), 6.dp, Modifier.fillMaxWidth())
            it.description?.let { description ->
                Text(
                    description, style = MaterialTheme.typography.bodyMedium, color = TvColors.Muted,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        next?.let { ProgrammeLine(it, current = false) }
    }
}

@Composable
private fun ProgrammeLine(programme: TvProgramme, current: Boolean) {
    val clock = tvTime.withZone(ZoneId.systemDefault())
    val label = if (current) "Сейчас" else "Далее"
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            "$label · ${clock.format(programme.start)}–${clock.format(programme.end)}",
            style = MaterialTheme.typography.titleMedium,
            color = if (current) TvColors.Green else TvColors.Muted,
        )
        Text(
            programme.title,
            style = if (current) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
            color = TvColors.Text,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

private val tvTime = DateTimeFormatter.ofPattern("HH:mm")
