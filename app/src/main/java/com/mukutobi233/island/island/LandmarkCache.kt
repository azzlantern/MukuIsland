package com.mukutobi233.island.island

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.mukutobi233.island.xposed.Xp
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * 静态 `.png` 城市地标内存与磁盘双层缓存（按需异步拉取并落盘 `cacheDir/mukuisland-landmarks`）。
 */
internal object LandmarkCache {
    private const val DIR_NAME = "mukuisland-landmarks"
    private const val MAX_MEM_ENTRIES = 10

    private val io = Executors.newSingleThreadExecutor { r ->
        Thread(r, "mukuisland-landmark-io").apply { isDaemon = true }
    }

    private val memCache = Collections.synchronizedMap(
        object : LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean =
                size > MAX_MEM_ENTRIES
        },
    )

    private val missingUrls = ConcurrentHashMap.newKeySet<String>()
    private val inFlightKeys = ConcurrentHashMap.newKeySet<String>()

    /**
     * 尝试从内存同步获取候选列表中第一张可用地标图；
     * 若未命中则后台异步读取磁盘/下载，完成后触发 [onReady] 刷新通知。
     */
    fun getOrFetch(context: Context, pick: LandmarkCatalog.Pick, onReady: () -> Unit): Bitmap? {
        for (url in pick.urls) {
            memCache[url]?.let { if (!it.isRecycled) return it }
        }
        val key = pick.urls.joinToString("|")
        if (key.isEmpty() || !inFlightKeys.add(key)) return null

        val cacheDir = File(context.cacheDir, DIR_NAME)
        io.execute {
            try {
                for (url in pick.urls) {
                    if (url in missingUrls) continue
                    val bmp = loadOrDownload(cacheDir, url) ?: continue
                    memCache[url] = bmp
                    Xp.mainHandler().post(onReady)
                    break
                }
            } finally {
                inFlightKeys.remove(key)
            }
        }
        return null
    }

    private fun loadOrDownload(dir: File, url: String): Bitmap? {
        val fileName = url.removePrefix(LandmarkCatalog.CDN).replace('/', '_')
        val file = File(dir, fileName)
        runCatching {
            if (file.isFile && file.length() > 0L) {
                val bytes = file.readBytes()
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { return it }
            }
        }

        val bytes = download(url)
        if (bytes == null) {
            missingUrls.add(url)
            return null
        }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        runCatching {
            if (dir.isDirectory || dir.mkdirs()) {
                val tmp = File(dir, "$fileName.part")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(file)) tmp.delete()
            }
        }
        return bmp
    }

    private fun download(url: String): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4_000
                readTimeout = 5_000
                instanceFollowRedirects = true
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            conn.inputStream.use { it.readBytes() }
        } catch (t: Throwable) {
            Xp.d("地标下载失败 $url: $t")
            null
        } finally {
            conn?.disconnect()
        }
    }

    fun cacheSizeBytes(context: Context): Long {
        val dir = File(context.cacheDir, DIR_NAME)
        if (!dir.isDirectory) return 0L
        return dir.listFiles()?.sumOf { it.length() } ?: 0L
    }

    fun clearAll(context: Context) {
        memCache.clear()
        missingUrls.clear()
        val dir = File(context.cacheDir, DIR_NAME)
        dir.listFiles()?.forEach { runCatching { it.delete() } }
    }
}
