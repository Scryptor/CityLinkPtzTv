package tv.citylink.app.lists

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tv.citylink.app.data.ListDocuments
import tv.citylink.app.data.ListReceiver
import tv.citylink.app.data.MAX_LIST_BYTES
import tv.citylink.app.data.MAX_LIST_TEXT
import java.nio.ByteBuffer

internal class LocalListDocuments(private val context: Context) : ListDocuments {
    override fun receiver(): ListReceiver = ListTransfer()

    override suspend fun text(bytes: ByteArray): String = withContext(Dispatchers.IO) {
        require(bytes.size in 1..MAX_LIST_BYTES) { "Выберите файл размером до 2 МБ" }
        val contents = if (String(bytes, 0, minOf(5, bytes.size), Charsets.US_ASCII) == "%PDF-") {
            PDFBoxResourceLoader.init(context)
            PDDocument.load(bytes).use { pdf ->
                require(pdf.numberOfPages in 1..40 && !pdf.isEncrypted) { "Нужен открытый текстовый PDF до 40 страниц" }
                PDFTextStripper().apply { sortByPosition = true }.getText(pdf)
            }
        } else {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        }
        require(contents.isNotBlank() && '\u0000' !in contents) { "Нужен TXT или PDF с выделяемым текстом" }
        require(contents.length <= MAX_LIST_TEXT) { "Слишком много текста в документе" }
        contents
    }
}
