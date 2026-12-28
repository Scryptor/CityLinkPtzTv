package tv.citylink.app.ui.nav

import androidx.navigation.NavHostController
import tv.citylink.app.AppContainer
import tv.citylink.app.data.api.dto.ContentDto

/**
 * Открыть Detail. Тайтл не из БД (каталог/поиск, id == 0) открывается через resolve:
 * полная карточка кладётся в [AppContainer.pendingResolve] — серверу нужны её поля.
 */
fun NavHostController.openDetail(
    item: ContentDto,
    container: AppContainer,
    searchQuery: String = "",
    searchType: String = "",
    playFilmKp: Int = 0,
) {
    if (item.id > 0) {
        navigate(Detail(id = item.id, searchQuery = searchQuery, searchType = searchType, playFilmKp = playFilmKp))
    } else {
        container.pendingResolve[resolveKey(item.sourceSite, item.sourceId)] = item
        navigate(Detail(sourceSite = item.sourceSite, sourceId = item.sourceId, searchQuery = searchQuery, searchType = searchType, playFilmKp = playFilmKp))
    }
}

fun resolveKey(site: String, sourceId: Int) = "$site:$sourceId"
