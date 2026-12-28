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
            val expected = lists.lists().first { it.name.startsWith("Marvel") }.entries
            val imported = draft.rows.map { row -> lists.lookup(row)?.key }
            assertEquals(expected.map { it.item.key },imported)
        }
    }
}
