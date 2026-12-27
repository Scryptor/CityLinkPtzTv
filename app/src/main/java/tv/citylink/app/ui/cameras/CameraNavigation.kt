package tv.citylink.app.ui.cameras

internal class CameraNavigation(private val size: Int, private val columns: Int) {
    fun horizontal(index: Int, delta: Int): Int {
        val next = index + delta
        return if (next in 0 until size && next / columns == index / columns) next else index
    }

    fun vertical(index: Int, delta: Int): Int {
        val row = index / columns + delta
        return if (row * columns in 0 until size) (index + columns * delta).coerceAtMost(size - 1) else index
    }

    fun page(index: Int, delta: Int): Int {
        if (size == 0) return -1
        val page = index / PAGE_SIZE + delta
        return if (page * PAGE_SIZE in 0 until size) (index + PAGE_SIZE * delta).coerceAtMost(size - 1) else index
    }

    companion object { const val PAGE_SIZE = 6 }
}

internal enum class CameraOkAction { Open, Toggle, None }

/** Удержание не должно превращаться в открытие соседней плитки после удаления из избранного. */
internal class CameraOkPress {
    private var down = false
    private var consumed = false

    fun down(): Boolean {
        if (down) return false
        down = true
        consumed = false
        return true
    }

    fun hold(): Boolean {
        if (!down || consumed) return false
        consumed = true
        return true
    }

    fun up(held: Boolean): CameraOkAction {
        val action = when {
            !down || consumed -> CameraOkAction.None
            held -> CameraOkAction.Toggle
            else -> CameraOkAction.Open
        }
        cancel()
        return action
    }

    fun cancel() { down = false }
}
