package tv.citylink.app.ui.player

import tv.citylink.app.data.api.dto.SkipSegmentDto

enum class MarkStep { POINT1, POINT2, CHOOSE }

enum class MarkType(val label: String) { INTRO("Заставка"), OUTRO("Титры"), CLEAR("Очистить") }

/**
 * Режим разметки заставки (↓ в плеере): Enter — точка 1, Enter — точка 2,
 * затем выбор типа. Точки упорядочиваются (p1 < p2). Чистый автомат без Android.
 */
class SkipMarkState {
    var step = MarkStep.POINT1
        private set
    var p1 = 0
        private set
    var p2 = 0
        private set
    var choice = MarkType.INTRO
        private set

    fun enter() {
        step = MarkStep.POINT1
        p1 = 0
        p2 = 0
        choice = MarkType.INTRO
    }

    fun press(posSec: Int): MarkStep {
        when (step) {
            MarkStep.POINT1 -> { p1 = posSec; step = MarkStep.POINT2 }
            MarkStep.POINT2 -> {
                p2 = posSec
                if (p1 > p2) p1 = p2.also { p2 = p1 }
                step = MarkStep.CHOOSE
            }
            MarkStep.CHOOSE -> Unit
        }
        return step
    }

    /** true — шаг назад внутри режима; false — выйти из режима. */
    fun back(): Boolean = when (step) {
        MarkStep.CHOOSE -> { step = MarkStep.POINT2; true }
        MarkStep.POINT2 -> { step = MarkStep.POINT1; true }
        MarkStep.POINT1 -> false
    }

    fun moveChoice(dir: Int) {
        val all = MarkType.entries
        choice = all[(all.indexOf(choice) + dir).coerceIn(0, all.lastIndex)]
    }

    /** (introStart, introEnd, outroOffset) для PUT /api/seasons/{id}/skip. */
    fun result(type: MarkType, durationSec: Int, existing: SkipSegmentDto?): Triple<Int, Int, Int> {
        val start = existing?.introStartSec ?: 0
        val end = existing?.introEndSec ?: 0
        val outro = existing?.outroOffsetSec ?: 0
        return when (type) {
            MarkType.INTRO -> Triple(p1, p2, outro)
            MarkType.OUTRO -> Triple(start, end, (durationSec - p1).coerceAtLeast(0))
            MarkType.CLEAR -> Triple(0, 0, 0)
        }
    }
}
