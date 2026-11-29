@file:OptIn(PublicPreviewAPI::class)

package app.needtoknow.ai

import android.content.Context
import android.graphics.Bitmap
import app.needtoknow.BuildConfig
import app.needtoknow.core.Checklist
import app.needtoknow.core.ChecklistContext
import app.needtoknow.core.Field
import app.needtoknow.core.Suggestion
import app.needtoknow.core.cloudPrompt
import app.needtoknow.core.parseChecklist
import app.needtoknow.core.parseSuggestions
import app.needtoknow.core.receiptPrompt
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.InferenceMode
import com.google.firebase.ai.InferenceSource
import com.google.firebase.ai.OnDeviceConfig
import com.google.firebase.ai.ai
import com.google.firebase.ai.DownloadStatus
import com.google.firebase.ai.OnDeviceModelStatus
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Two separate Firebase apps, like the Chrome workspace: one for the private receipt (on-device
 * only, no network), one for the approved request text (cloud only, protected by App Check).
 */
object FirebaseSetup {
    val configured: Boolean
        get() = BuildConfig.FIREBASE_API_KEY.isNotBlank() &&
            BuildConfig.FIREBASE_PROJECT_ID.isNotBlank() &&
            BuildConfig.FIREBASE_APP_ID.isNotBlank()

    private const val RECEIPT_APP = "need-to-know-receipt"
    private const val CHECKLIST_APP = "need-to-know-checklist"

    fun receiptApp(context: Context): FirebaseApp = app(context, RECEIPT_APP, appCheck = false)

    fun checklistApp(context: Context): FirebaseApp {
        check(configured) { "Add the Firebase configuration to android/local.properties to use cloud AI." }
        return app(context, CHECKLIST_APP, appCheck = true)
    }

    @Synchronized
    private fun app(context: Context, name: String, appCheck: Boolean): FirebaseApp {
        FirebaseApp.getApps(context).firstOrNull { it.name == name }?.let { return it }
        val options = if (configured) {
            FirebaseOptions.Builder()
                .setApiKey(BuildConfig.FIREBASE_API_KEY)
                .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                .setApplicationId(BuildConfig.FIREBASE_APP_ID)
                .build()
        } else {
            // On-device inference makes no Firebase network calls, so a source checkout without a
            // Firebase project can still run Gemini Nano. Cloud calls stay disabled in that case.
            FirebaseOptions.Builder()
                .setApiKey("local-only")
                .setProjectId("need-to-know-local")
                .setApplicationId("1:000000000000:android:0000000000000000")
                .build()
        }
        val app = FirebaseApp.initializeApp(context.applicationContext, options, name)
        if (appCheck) AppCheckSetup.install(app)
        return app
    }
}

/** Reads a receipt with Gemini Nano through Firebase AI Logic in ONLY_ON_DEVICE mode. */
class OnDeviceReader(private val context: Context) {
    private val model: GenerativeModel by lazy {
        Firebase.ai(FirebaseSetup.receiptApp(context), GenerativeBackend.googleAI()).generativeModel(
            modelName = BuildConfig.CLOUD_MODEL,
            onDeviceConfig = OnDeviceConfig(mode = InferenceMode.ONLY_ON_DEVICE, maxOutputTokens = 256),
        )
    }

    suspend fun status(): OnDeviceModelStatus = model.onDeviceExtension?.checkStatus() ?: OnDeviceModelStatus.UNAVAILABLE

    fun download(): Flow<DownloadStatus> = model.onDeviceExtension?.download() ?: emptyFlow()

    suspend fun warmUp() {
        model.onDeviceExtension?.warmUp()
    }

    data class Result(val suggestions: Map<Field, Suggestion>, val source: InferenceSource, val prompt: String, val raw: String)

    suspend fun read(image: Bitmap, checklist: Checklist): Result {
        val prompt = receiptPrompt(checklist)
        val input = content {
            image(scaledForModel(image))
            text(prompt)
        }
        val response = withBusyRetry { model.generateContent(input) }
        check(response.inferenceSource == InferenceSource.ON_DEVICE) { "The SDK did not confirm local inference." }
        val raw = response.text.orEmpty()
        return Result(parseSuggestions(raw, checklist), response.inferenceSource, prompt, raw)
    }

    private fun scaledForModel(image: Bitmap): Bitmap {
        val longest = maxOf(image.width, image.height)
        if (longest <= MAX_MODEL_EDGE) return image
        val scale = MAX_MODEL_EDGE.toFloat() / longest
        return Bitmap.createScaledBitmap(image, (image.width * scale).toInt(), (image.height * scale).toInt(), true)
    }

    private companion object {
        const val MAX_MODEL_EDGE = 1536
    }
}

/** Interprets approved request text with cloud Gemini through Firebase AI Logic in ONLY_IN_CLOUD mode. */
class CloudChecklist(private val context: Context) {
    private val checklistSchema = Schema.obj(
        mapOf(
            "title" to Schema.string(),
            "items" to Schema.array(
                Schema.obj(
                    mapOf(
                        "field" to Schema.enumeration(Field.entries.map { it.id }),
                        "evidence" to Schema.string("An exact excerpt of the recipient’s request"),
                        "note" to Schema.string(),
                    ),
                ),
            ),
            "questions" to Schema.array(Schema.string()),
        ),
    )

    data class Result(val checklist: Checklist, val source: InferenceSource, val prompt: String)

    suspend fun analyze(request: ChecklistContext): Result {
        val model = Firebase.ai(FirebaseSetup.checklistApp(context), GenerativeBackend.googleAI()).generativeModel(
            modelName = BuildConfig.CLOUD_MODEL,
            generationConfig = generationConfig {
                maxOutputTokens = 1600
                responseMimeType = "application/json"
                responseSchema = checklistSchema
            },
            onDeviceConfig = OnDeviceConfig(mode = InferenceMode.ONLY_IN_CLOUD),
        )
        val prompt = cloudPrompt(request)
        val response = model.generateContent(prompt)
        check(response.inferenceSource == InferenceSource.IN_CLOUD) { "The SDK did not confirm cloud inference." }
        return Result(parseChecklist(response.text.orEmpty(), request), response.inferenceSource, prompt)
    }
}

/** Gemini Nano returns BUSY under load; back off and retry a few times. */
private suspend fun <T> withBusyRetry(block: suspend () -> T): T {
    var attempt = 0
    while (true) {
        try {
            return block()
        } catch (error: Exception) {
            val busy = error.toString().contains("BUSY", ignoreCase = true)
            if (!busy || attempt >= 3) throw error
            attempt++
            delay(1_000L * attempt * attempt)
        }
    }
}
