package tv.citylink.app.films

internal class TestFilmStore : FilmOrderStore {
    private val choices = mutableMapOf<String, Boolean>()
    private var data = emptyList<StoredCycle>()
    override fun story(id: String) = choices[id] == true
    override fun select(id: String, story: Boolean) { choices[id] = story }
    override fun saved() = data
    override fun save(cycles: List<StoredCycle>) { data = cycles.toList() }
}
