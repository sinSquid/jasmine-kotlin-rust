package app.jasmine.nativeclient

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

internal data class ChapterLink(val id: Long, val title: String)
internal data class Album(val id: Long, val title: String, val chapters: List<ChapterLink>, val favorite: Boolean?,
    val authors: List<String>, val description: String, val tags: List<String>)
internal data class Chapter(val title: String, val pageCount: Int, val payload: JSONObject)
internal data class ReaderPage(val file: File, val width: Int, val height: Int, val bitmap: Bitmap)
internal data class PageLocation(val file: File, val width: Int, val height: Int)
internal class WebsiteVerificationRequired : IOException()
internal class FavoriteLoginRequired : IOException()

internal class ReaderCache(private val directory: File) {
    private val access = ReentrantReadWriteLock(true)

    fun <T> read(account: Long?, action: (File) -> T): T = access.read {
        action(directory.resolve(account?.toString() ?: "guest"))
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        access.write { check(directory.deleteRecursively()) }
    }
}

internal class ReaderGateway(
    private val cache: ReaderCache,
    private val api: String?,
    private val images: String?,
    private val proxy: String? = null,
    private val session: AccountSession? = null,
) {
    suspend fun probeRoute(route: NetworkRoute): JSONObject = withContext(Dispatchers.IO) {
        invoke(JSONObject().put("method", "probe_route").put("kind", route.key), includeAccount = false)
    }

    suspend fun refreshRoutes(): RouteRefresh = withContext(Dispatchers.IO) {
        RouteRefresh.decode(invoke(JSONObject().put("method", "refresh_routes"), includeAccount = false))
    }

    suspend fun weekly(): JSONObject = withContext(background) {
        invoke(JSONObject().put("method", "weekly_options"))
    }

    suspend fun catalogDirectory(): CatalogDirectory = withContext(background) {
        val data = invoke(JSONObject().put("method", "catalog_directory"))
        val categories = data.getJSONArray("categories")
        val blocks = data.getJSONArray("blocks")
        CatalogDirectory(
            categories = List(categories.length()) { index ->
                val category = categories.getJSONObject(index)
                category.getString("slug") to category.getString("name")
            },
            blocks = List(blocks.length()) { index ->
                val block = blocks.getJSONObject(index)
                val tags = block.getJSONArray("content")
                block.getString("title") to List(tags.length()) { tags.getString(it) }
            },
        )
    }

    suspend fun comments(album: Long, page: Int): JSONObject = withContext(background) {
        invoke(JSONObject().put("method", "comments").put("album", album).put("page", page))
    }

    suspend fun discussionLogin(website: String, username: String, password: String): JSONObject = withContext(background) {
        invoke(JSONObject().put("method", "discussion_login").put("website", website)
            .put("username", username).put("password", password), includeAccount = false)
    }

    suspend fun publishComment(website: String, discussion: JSONObject, album: Long, text: String, reply: Long?, author: String) = withContext(background) {
        invoke(JSONObject().put("method", "publish_comment").put("website", website)
            .put("web_session", discussion).put("album", album).put("text", text).put("reply", reply).put("author", author),
            includeAccount = false)
    }

    suspend fun dailyCheckInStatus(day: Int): Boolean = withContext(background) {
        invoke(JSONObject().put("method", "daily_check_in_status").put("day", day)).getBoolean("signed")
    }

    suspend fun checkIn(day: Int): String = withContext(background) {
        invoke(JSONObject().put("method", "check_in").put("day", day)).getString("message")
    }

    suspend fun login(username: String, password: String): AccountSession = withContext(background) {
        val data = invoke(JSONObject().put("method", "login").put("username", username).put("password", password))
        AccountSession.decode(data.toString()) ?: throw IOException("invalid login response")
    }

    suspend fun toggleFavorite(id: Long): Boolean = withContext(background) {
        invoke(JSONObject().put("method", "toggle_favorite").put("id", id)).getBoolean("favorite")
    }

    suspend fun manageFolder(operation: String, folder: Long? = null, name: String? = null, album: Long? = null) = withContext(background) {
        val mutation = JSONObject().put("operation", operation).put("folder", folder).put("name", name).put("album", album)
        invoke(JSONObject().put("method", "manage_folder").put("mutation", mutation))
    }

    suspend fun catalog(filter: CatalogQuery, page: Int): CatalogPage = withContext(background) {
        val data = invoke(JSONObject().put("method", "catalog").put("filter", filter.payload())
            .put("page", page).put("order", filter.order))
        val items = data.getJSONArray("items")
        val folders = data.getJSONArray("folders")
        CatalogPage(
            List(items.length()) { index ->
                val item = items.getJSONObject(index)
                CatalogItem(item.getLong("id"), item.getString("title"), item.getString("author"))
            },
            if (data.isNull("total")) null else data.getLong("total"),
            List(folders.length()) { index ->
                val folder = folders.getJSONObject(index)
                folder.getLong("id") to folder.getString("name")
            },
        )
    }

    suspend fun album(id: Long): Album = withContext(background) {
        val data = invoke(JSONObject().put("method", "album").put("id", id))
        val chapters = data.getJSONArray("chapters")
        Album(
            data.getLong("id"),
            data.getString("title"),
            List(chapters.length()) { index ->
                val chapter = chapters.getJSONObject(index)
                ChapterLink(chapter.getLong("id"), chapter.getString("title"))
            },
            if (data.isNull("favorite")) null else data.getBoolean("favorite"),
            data.getJSONArray("authors").let { List(it.length()) { index -> it.getString(index) } },
            if (data.isNull("description")) "" else data.getString("description"),
            data.getJSONArray("tags").let { List(it.length()) { index -> it.getString(index) } },
        )
    }

    suspend fun cover(id: Long): Bitmap? = artwork(JSONObject().put("method", "cover").put("id", id), 600, 800)

    suspend fun avatar(name: String): Bitmap? = artwork(JSONObject().put("method", "avatar").put("name", name), 160, 160)

    private suspend fun artwork(request: JSONObject, maxWidth: Int, maxHeight: Int): Bitmap? = withContext(artworkIo) {
        cache.read(session?.uid) { directory ->
            val data = invoke(request.put("cache", directory.absolutePath))
            val path = data.getString("path")
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, options)
            var sample = 1
            while (options.outWidth / sample > maxWidth || options.outHeight / sample > maxHeight) sample *= 2
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }

    suspend fun chapter(album: Long, chapter: Long): Chapter = withContext(background) {
        val data = invoke(JSONObject().put("method", "chapter").put("album", album).put("chapter", chapter))
        Chapter(data.getString("title"), data.getJSONArray("pages").length(), data)
    }

    suspend fun page(chapter: Chapter, index: Int, viewportWidth: Int): ReaderPage = withContext(background) {
        cache.read(session?.uid) { directory ->
            decodePage(fetch(chapter, index, directory), viewportWidth)
        }
    }

    suspend fun downloadPage(chapter: Chapter, index: Int, root: File): PageLocation = withContext(Dispatchers.IO) {
        fetch(chapter, index, root)
    }

    private fun fetch(chapter: Chapter, index: Int, directory: File): PageLocation {
        val data = invoke(JSONObject().put("method", "page").put("chapter", chapter.payload)
            .put("index", index).put("cache", directory.absolutePath))
        return PageLocation(File(data.getString("path")), data.getInt("width"), data.getInt("height"))
    }

    companion object {
        internal suspend fun offlinePage(location: PageLocation, viewportWidth: Int): ReaderPage = withContext(background) {
            decodePage(location, viewportWidth)
        }

        private fun decodePage(location: PageLocation, viewportWidth: Int): ReaderPage {
            val (file, width, height) = location
            var sample = 1
            while (width / (sample * 2) >= viewportWidth) sample *= 2
            while ((width / sample).toLong() * (height / sample) > 4_194_304 || height / sample > 8192) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = BitmapFactory.decodeFile(file.absolutePath, options) ?: throw IOException("invalid image")
            return ReaderPage(file, width, height, bitmap)
        }

        @OptIn(ExperimentalCoroutinesApi::class)
        private val background = Dispatchers.IO.limitedParallelism(2)
        @OptIn(ExperimentalCoroutinesApi::class)
        private val artworkIo = Dispatchers.IO.limitedParallelism(2)
    }

    private fun invoke(request: JSONObject, includeAccount: Boolean = true): JSONObject {
        if (api != null) request.put("api", api)
        if (images != null) request.put("images", images)
        if (proxy != null) request.put("proxy", proxy)
        if (session != null && includeAccount) request.put("session", session.payload)
        val response = NativeCore.request(request.toString()) ?: throw IOException("reader unavailable")
        val parsed = JSONObject(response)
        if (parsed.has("error")) {
            val error = parsed.getString("error")
            if (error == "website_verification_required") throw WebsiteVerificationRequired()
            if (error == "favorite_login_required") throw FavoriteLoginRequired()
            throw IOException(error)
        }
        return parsed.getJSONObject("data")
    }

}
