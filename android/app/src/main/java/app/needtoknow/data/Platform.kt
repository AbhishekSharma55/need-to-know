package app.needtoknow.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.Settings
import app.needtoknow.core.Box
import app.needtoknow.core.OcrLine
import app.needtoknow.core.SavedChecklist
import app.needtoknow.core.groupRows
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** ML Kit's bundled Latin recognizer runs fully on the device and needs no download. */
class LocalOcr {
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    suspend fun rows(image: Bitmap): List<OcrLine> {
        val text = recognizer.process(InputImage.fromBitmap(image, 0)).await()
        val lines = text.textBlocks.flatMap { block -> block.lines }.map { line ->
            OcrLine(line.text, line.boundingBox?.let { Box(it.left, it.top, it.right, it.bottom) })
        }
        return groupRows(lines)
    }
}

object Images {
    private const val MAX_EDGE = 2048

    suspend fun fromUri(context: Context, uri: Uri): Bitmap =
        decode(ImageDecoder.createSource(context.contentResolver, uri))

    suspend fun fromAsset(context: Context, name: String): Bitmap =
        decode(ImageDecoder.createSource(context.assets, name))

    fun captureFile(context: Context): File =
        File(context.cacheDir, "captures").apply { mkdirs() }.resolve("receipt.jpg")

    /** Software bitmap, EXIF-rotated by ImageDecoder, scaled to at most 2048 px on its long edge. */
    private suspend fun decode(source: ImageDecoder.Source): Bitmap = withContext(Dispatchers.IO) {
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > MAX_EDGE) {
                val scale = MAX_EDGE.toFloat() / longest
                decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
            }
        }
    }
}

data class NetworkState(val online: Boolean, val airplane: Boolean) {
    val label: String
        get() = when {
            airplane && !online -> "Airplane mode · offline"
            !online -> "Offline"
            airplane -> "Airplane mode · Wi-Fi on"
            else -> "Online"
        }
}

fun readNetworkState(context: Context): NetworkState {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val capabilities = manager?.getNetworkCapabilities(manager.activeNetwork)
    val online = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    val airplane = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
    return NetworkState(online, airplane)
}

@Serializable
data class HistoryEntry(
    val id: String,
    val title: String,
    val fields: List<String>,
    val at: String,
    val status: String,
)

/** Checklists and the opt-in disclosure history stay in app-private storage. Backups are disabled. */
class LocalStore(context: Context) {
    private val prefs = context.getSharedPreferences("need-to-know", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun checklists(): List<SavedChecklist> = read("checklists")
    fun saveChecklists(items: List<SavedChecklist>) = write("checklists", items)

    fun history(): List<HistoryEntry> = read("history")
    fun saveHistory(items: List<HistoryEntry>) = write("history", items)

    private inline fun <reified T> read(key: String): List<T> =
        runCatching { json.decodeFromString<List<T>>(prefs.getString(key, null) ?: "[]") }.getOrDefault(emptyList())

    private inline fun <reified T> write(key: String, items: List<T>) {
        prefs.edit().putString(key, json.encodeToString(items)).apply()
    }
}
