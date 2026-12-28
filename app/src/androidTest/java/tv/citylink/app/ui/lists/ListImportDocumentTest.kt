package tv.citylink.app.ui.lists

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import tv.citylink.app.App
import tv.citylink.app.data.parseListText

/** Не кладём пользовательский PDF в репозиторий. Фикстура передаётся только в тестовый эмулятор. */
class ListImportDocumentTest {
    @Test fun readMarvelPdfOnAndroidTv() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App
        val file = app.filesDir.resolve("test-marvel.pdf")
        assumeTrue(file.exists())
        runBlocking {
            val backend = app.container.backend
            val text = checkNotNull(backend.listDocuments).text(file.readBytes())
            val draft = parseListText(text)
            assertEquals(text.take(1200), 26, draft.rows.size)
            assertEquals(1, draft.rows[14].season)
            assertEquals(2, draft.rows[21].season)
            assertTrue(draft.rows[11].note.contains("титр"))
            assertTrue(draft.rows[12].note.contains("титр"))
            val lists = checkNotNull(backend.watchLists)
            // Исходный PDF на 26 пунктов не меняется при расширении встроенной подборки.
            val originalIds = listOf(6311,11179,6235,8103,12558,12596,21150,21002,18890,19741,22499,
                25078,24092,27159,35212,33763,27718,37007,37860,39434,41183,35212,45720,46275,46754,49533)
            val expected = originalIds.mapIndexed { index, id ->
                Triple(if (id == 35212 || id == 33763) "serial" else "video", id, draft.rows[index].season)
            }
            assertEquals(expected, draft.rows.map { row -> lists.lookup(row)?.key })
        }
    }

    @Test fun importExpandedTextWithSeasonsAndNotes() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App
        val file = app.filesDir.resolve("test-marvel-56.txt")
        assumeTrue(file.exists())
        runBlocking {
            val backend = app.container.backend
            val draft = parseListText(checkNotNull(backend.listDocuments).text(file.readBytes()))
            assertEquals("Marvel", draft.name)
            assertEquals(56, draft.rows.size)
            val lists = checkNotNull(backend.watchLists)
            val expected = lists.lists().single { it.name == draft.name }.entries.map { it.item }
            val imported = draft.rows.map { row -> checkNotNull(lists.lookup(row)) { row.label } }
            assertEquals(expected.map { it.key }, imported.map { it.key })
            assertEquals(expected.map { it.note }, imported.map { it.note })
            assertEquals(expected.map { it.displayYear }, imported.map { it.displayYear })
        }
    }
}
