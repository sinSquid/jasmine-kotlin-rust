package app.jasmine.nativeclient

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.text.SimpleDateFormat
import java.util.Date
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext

internal enum class ExportFormat(val label: String, val suffix: String) {
    Original("原图目录", ""), Zip("ZIP", "zip"), Cbz("CBZ", "cbz"), Pdf("PDF", "pdf"), Epub("EPUB", "epub"), Xlsx("收藏 XLSX", "xlsx"),
}

internal class OfflineTransfer(private val context: Context, private val store: OfflineStore) {
    private val resolver = context.contentResolver

    suspend fun importZip(uri: Uri, account: Long): String = importBook(account, name(uri)) { directory ->
        val input = checkNotNull(resolver.openInputStream(uri))
        val pages = mutableListOf<Pair<String, PageLocation>>()
        ZipInputStream(input.buffered()).use { zip ->
            var count = 0
            while (true) {
                coroutineContext.ensureActive()
                val item = zip.nextEntry ?: break
                check(++count <= 16384)
                val extension = extension(item.name)
                if (!item.isDirectory && extension != null) {
                    val target = directory.resolve("${pages.size}.$extension")
                    target.outputStream().buffered().use { copyLimited(zip, it) }
                    pages.add(item.name to location(target))
                } else if (!item.isDirectory) {
                    copyLimited(zip, discard)
                }
                zip.closeEntry()
            }
        }
        pages.sortedWith(compareBy(naturalNames) { it.first }).map { it.second }
    }

    suspend fun importFolder(tree: Uri, account: Long): String {
        val treeId = DocumentsContract.getTreeDocumentId(tree)
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, treeId)
        return importBook(account, name(root)) { directory ->
            val entries = mutableListOf<Pair<String, Uri>>()
            val pending = ArrayDeque<Pair<String, String>>().apply { add("" to treeId) }
            val visited = mutableSetOf<String>()
            while (pending.isNotEmpty()) {
                coroutineContext.ensureActive()
                val (prefix, parent) = pending.removeFirst()
                if (!visited.add(parent)) continue
                val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
                resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE),
                    null, null, null)?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        val childName = prefix + cursor.getString(1)
                        if (cursor.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) pending.add(childName + "/" to id)
                        else if (extension(childName) != null) entries.add(childName to DocumentsContract.buildDocumentUriUsingTree(tree, id))
                        check(entries.size + pending.size + visited.size <= 16384)
                    }
                }
            }
            entries.sortedWith(compareBy(naturalNames) { it.first }).mapIndexed { index, (fileName, file) ->
                coroutineContext.ensureActive()
                val target = directory.resolve("$index.${extension(fileName)}")
                checkNotNull(resolver.openInputStream(file)).use { input ->
                    target.outputStream().buffered().use { copyLimited(input, it) }
                }
                location(target)
            }
        }
    }

    suspend fun export(entry: DownloadEntry, format: ExportFormat, output: Uri) = withContext(Dispatchers.IO) {
        val chapter = store.open(entry)
        if (format == ExportFormat.Original) {
            val directory = DocumentsContract.buildDocumentUriUsingTree(output, DocumentsContract.getTreeDocumentId(output))
            for ((index, page) in chapter.files.withIndex()) {
                coroutineContext.ensureActive()
                val ext = page.file.extension
                val target = checkNotNull(DocumentsContract.createDocument(resolver, directory, mime(ext), pageName(index, ext)))
                try {
                    checkNotNull(resolver.openOutputStream(target)).use { stream -> page.file.inputStream().use { it.copyTo(stream) } }
                } catch (error: Exception) {
                    runCatching { DocumentsContract.deleteDocument(resolver, target) }
                    throw error
                }
            }
        } else {
            checkNotNull(resolver.openOutputStream(output, "w")).buffered().use { stream ->
                when (format) {
                    ExportFormat.Zip, ExportFormat.Cbz -> zipPages(chapter, stream)
                    ExportFormat.Epub -> epub(chapter, entry, stream)
                    ExportFormat.Pdf -> pdf(chapter.files, stream)
                    else -> error("unsupported chapter export")
                }
            }
        }
    }

    suspend fun exportFavorites(gateway: ReaderGateway, output: Uri) = withContext(Dispatchers.IO) {
        val entries = linkedMapOf<Long, CatalogItem>()
        var page = 1
        var received = 0L
        while (true) {
            coroutineContext.ensureActive()
            val result = gateway.catalog(CatalogQuery.Favorites(), page++)
            val previous = entries.size
            result.items.forEach { entries[it.id] = it }
            received += result.items.size
            if (entries.size == previous || (result.total != null && received >= result.total)) break
        }
        checkNotNull(resolver.openOutputStream(output, "w")).buffered().use { spreadsheet(entries.values, it) }
    }

    private suspend fun importBook(account: Long, title: String, read: suspend (File) -> List<PageLocation>): String = withContext(Dispatchers.IO) {
        val id = imports.updateAndGet { previous -> maxOf(previous + 1, 1_000_000_000_000_000 + System.currentTimeMillis()) }
        val folder = context.filesDir.resolve("offline-images").resolve(account.toString()).resolve(id.toString())
        check(folder.mkdirs())
        var committed = false
        try {
            val pages = read(folder)
            check(pages.isNotEmpty())
            coroutineContext.ensureActive()
            store.importCompleted(DownloadKey(account, id, id), title, pages)
            committed = true
            title
        } finally {
            if (!committed) folder.deleteRecursively()
        }
    }

    private fun name(uri: Uri): String = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0)?.substringBeforeLast('.') else null
    }.orEmpty().ifBlank { "导入漫画" }

    private fun location(file: File): PageLocation {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        check(bounds.outWidth in 1..32768 && bounds.outHeight in 1..32768 && bounds.outWidth.toLong() * bounds.outHeight <= 33_554_432)
        return PageLocation(file, bounds.outWidth, bounds.outHeight)
    }

    private suspend fun zipPages(chapter: OfflineChapter, output: OutputStream) {
        ZipOutputStream(output).use { zip ->
            chapter.files.forEachIndexed { index, page ->
                coroutineContext.ensureActive()
                zip.entry(pageName(index, page.file.extension)) { page.file.inputStream().use { it.copyTo(zip) } }
            }
        }
    }

    private suspend fun epub(chapter: OfflineChapter, entry: DownloadEntry, output: OutputStream) {
        val title = xml(chapter.title)
        val images = StringBuilder()
        val spine = StringBuilder()
        val manifest = StringBuilder()
        ZipOutputStream(output).use { zip ->
            val mimetype = "application/epub+zip".toByteArray()
            zip.putNextEntry(ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mimetype.size.toLong()
                crc = CRC32().apply { update(mimetype) }.value
            })
            zip.write(mimetype)
            zip.closeEntry()
            zip.text("META-INF/container.xml", """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="EPUB/book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
            chapter.files.forEachIndexed { index, page ->
                coroutineContext.ensureActive()
                val original = page.file.extension
                val ext = if (original in setOf("jpg", "jpeg", "png", "gif")) original else "jpg"
                val image = "image${index}.$ext"
                val pageFile = "page$index.xhtml"
                images.append("<li><a href=\"").append(pageFile).append("\">").append(index + 1).append("</a></li>")
                manifest.append("<item id=\"i$index\" href=\"$image\" media-type=\"${mime(ext)}\"/>")
                manifest.append("<item id=\"p$index\" href=\"$pageFile\" media-type=\"application/xhtml+xml\"/>")
                spine.append("<itemref idref=\"p$index\"/>")
                zip.entry("EPUB/$image") {
                    if (ext == original) page.file.inputStream().use { it.copyTo(zip) }
                    else sampleBitmap(page).useBitmap { check(it.compress(Bitmap.CompressFormat.JPEG, 90, zip)) }
                }
                zip.text("EPUB/$pageFile", """<html xmlns="http://www.w3.org/1999/xhtml"><head><title>$title</title></head><body><img src="$image" alt="${index + 1}" style="width:100%;height:auto"/></body></html>""")
            }
            zip.text("EPUB/nav.xhtml", """<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>$title</title></head><body><nav epub:type="toc"><ol>$images</ol></nav></body></html>""")
            val modified = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT)
                .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())
            zip.text("EPUB/book.opf", """<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">${entry.key.workName}</dc:identifier><dc:title>$title</dc:title><dc:language>zh</dc:language><meta property="dcterms:modified">$modified</meta></metadata><manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>$manifest</manifest><spine>$spine</spine></package>""")
        }
    }

    private suspend fun pdf(pages: List<PageLocation>, output: OutputStream) {
        val stream = PdfOutput(output)
        stream.write("%PDF-1.4\n".toByteArray())
        stream.obj(1, "<< /Type /Catalog /Pages 2 0 R >>")
        stream.obj(2, "<< /Type /Pages /Count ${pages.size} /Kids [${pages.indices.joinToString(" ") { "${3 + it * 3} 0 R" }}] >>")
        pages.forEachIndexed { index, page ->
            coroutineContext.ensureActive()
            sampleBitmap(page).useBitmap { bitmap ->
                val jpeg = ByteArrayOutputStream().also { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }.toByteArray()
                val id = 3 + index * 3
                val (width, height) = bitmap.width to bitmap.height
                stream.obj(id, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $width $height] /Resources << /XObject << /I ${id + 1} 0 R >> >> /Contents ${id + 2} 0 R >>")
                stream.obj(id + 1, "<< /Type /XObject /Subtype /Image /Width $width /Height $height /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpeg.size} >>", jpeg)
                val paint = "q $width 0 0 $height 0 0 cm /I Do Q".toByteArray()
                stream.obj(id + 2, "<< /Length ${paint.size} >>", paint)
            }
        }
        stream.finish()
    }

    private suspend fun spreadsheet(items: Collection<CatalogItem>, output: OutputStream) {
        ZipOutputStream(output).use { zip ->
            zip.text("[Content_Types].xml", """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>""")
            zip.text("_rels/.rels", """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            zip.text("xl/workbook.xml", """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="收藏" sheetId="1" r:id="rId1"/></sheets></workbook>""")
            zip.text("xl/_rels/workbook.xml.rels", """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>""")
            zip.entry("xl/worksheets/sheet1.xml") {
                zip.write("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""".toByteArray())
                fun row(columns: List<String>) = zip.write(columns.joinToString("", "<row>", "</row>") { "<c t=\"inlineStr\"><is><t>${xml(it)}</t></is></c>" }.toByteArray())
                row(listOf("作品编号", "标题", "作者"))
                for (item in items) { coroutineContext.ensureActive(); row(listOf(item.id.toString(), item.title, item.author)) }
                zip.write("</sheetData></worksheet>".toByteArray())
            }
        }
    }

    private fun sampleBitmap(page: PageLocation): Bitmap {
        var sample = 1
        while (page.width / sample > 1536 || page.height / sample > 4096) sample *= 2
        return checkNotNull(BitmapFactory.decodeFile(page.file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample }))
    }

    private companion object {
        val imports = AtomicLong()
        val discard = object : OutputStream() {
            override fun write(b: Int) = Unit
            override fun write(b: ByteArray, off: Int, len: Int) = Unit
        }
        val naturalNames = compareBy<String> { name -> Regex("[0-9]+").replace(name.lowercase(Locale.ROOT)) { it.value.padStart(16, '0') } }.thenBy { it }
        fun pageName(index: Int, extension: String) = "${(index + 1).toString().padStart(5, '0')}.$extension"
        fun extension(name: String): String? = name.substringAfterLast('.', "").lowercase(Locale.ROOT).takeIf { it in setOf("png", "jpg", "jpeg", "gif", "webp") }
        fun mime(ext: String) = if (ext == "jpg" || ext == "jpeg") "image/jpeg" else "image/$ext"
        fun xml(value: String): String = value.filter { it == '\n' || it == '\r' || it == '\t' || !it.isISOControl() }
            .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

        suspend fun copyLimited(input: InputStream, output: OutputStream) {
            val buffer = ByteArray(64 * 1024)
            var bytes = 0L
            while (true) {
                coroutineContext.ensureActive()
                val size = input.read(buffer)
                if (size < 0) break
                bytes += size
                check(bytes <= 32L * 1024 * 1024)
                output.write(buffer, 0, size)
            }
        }
    }
}

private inline fun ZipOutputStream.entry(name: String, write: () -> Unit) {
    putNextEntry(ZipEntry(name))
    write()
    closeEntry()
}

private fun ZipOutputStream.text(name: String, value: String) = entry(name) { write(value.toByteArray()) }

private inline fun Bitmap.useBitmap(action: (Bitmap) -> Unit) {
    try { action(this) } finally { recycle() }
}

private class PdfOutput(private val target: OutputStream) {
    private var offset = 0L
    private val entries = mutableListOf<Long>()

    fun write(bytes: ByteArray) { target.write(bytes); offset += bytes.size }
    private fun text(text: String) = write(text.toByteArray())

    fun obj(id: Int, description: String, stream: ByteArray? = null) {
        entries.add(offset)
        text("$id 0 obj\n$description\n")
        if (stream != null) {
            text("stream\n")
            write(stream)
            text("\nendstream\n")
        }
        text("endobj\n")
    }

    fun finish() {
        val xref = offset
        text("xref\n0 ${entries.size + 1}\n0000000000 65535 f \n")
        entries.forEach { text("${it.toString().padStart(10, '0')} 00000 n \n") }
        text("trailer\n<< /Size ${entries.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
    }
}
