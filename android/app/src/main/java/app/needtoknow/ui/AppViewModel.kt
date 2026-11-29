@file:OptIn(PublicPreviewAPI::class)

package app.needtoknow.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.needtoknow.ai.AppCheckSetup
import app.needtoknow.ai.CloudChecklist
import app.needtoknow.ai.FirebaseSetup
import app.needtoknow.ai.OnDeviceReader
import app.needtoknow.core.Checklist
import app.needtoknow.core.ChecklistContext
import app.needtoknow.core.ChecklistItem
import app.needtoknow.core.DemoData
import app.needtoknow.core.ExportRow
import app.needtoknow.core.ExportScore
import app.needtoknow.core.Field
import app.needtoknow.core.FieldStatus
import app.needtoknow.core.FixtureReceipt
import app.needtoknow.core.OcrLine
import app.needtoknow.core.SavedChecklist
import app.needtoknow.core.cloudPrompt
import app.needtoknow.core.createContext
import app.needtoknow.core.exportHtml
import app.needtoknow.core.exportRows
import app.needtoknow.core.exportText
import app.needtoknow.core.normalizeForMatch
import app.needtoknow.core.parseManifest
import app.needtoknow.core.parseReceiptText
import app.needtoknow.core.scoreExport
import app.needtoknow.core.verifyValue
import app.needtoknow.data.HistoryEntry
import app.needtoknow.data.Images
import app.needtoknow.data.LocalOcr
import app.needtoknow.data.LocalStore
import app.needtoknow.data.NetworkState
import app.needtoknow.data.readNetworkState
import com.google.firebase.ai.DownloadStatus
import com.google.firebase.ai.OnDeviceModelStatus
import com.google.firebase.ai.type.PublicPreviewAPI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.util.UUID

data class FieldState(
    val value: String,
    val status: FieldStatus,
    val rowIndex: Int? = null,
    val conflictWith: Field? = null,
    val aiSource: String? = null,
)

/** One AI or OCR step, recorded so the Proof tab can show exactly what left the device. */
data class BoundaryEvent(
    val at: Instant,
    val channel: String,
    val requestedMode: String,
    val reportedSource: String,
    val leftDevice: Boolean,
    val network: String,
    val payload: String,
    val durationMs: Long,
)

data class EvalRow(
    val receipt: String,
    val request: String,
    val method: String,
    val score: ExportScore?,
    val verified: Int = 0,
    val durationMs: Long = 0,
    val error: String? = null,
)

data class UiState(
    val checklists: List<SavedChecklist>,
    val selectedId: String,
    val draft: String = "",
    val pendingContext: ChecklistContext? = null,
    val manualFields: Set<Field> = emptySet(),
    val receipt: Bitmap? = null,
    val receiptName: String = "",
    val rows: List<OcrLine> = emptyList(),
    val fields: Map<Field, FieldState> = emptyMap(),
    val selected: Set<Field> = emptySet(),
    val active: Field? = null,
    val modelStatus: String = "Checking Gemini Nano…",
    val nanoReady: Boolean = false,
    val nanoDownloadable: Boolean = false,
    val nanoUnsupported: Boolean = false,
    val busy: String? = null,
    val requestMessage: String? = null,
    val receiptMessage: String? = null,
    val exportMessage: String? = null,
    val events: List<BoundaryEvent> = emptyList(),
    val history: List<HistoryEntry> = emptyList(),
    val remember: Boolean = false,
    val network: NetworkState = NetworkState(online = false, airplane = false),
    val fixtures: List<FixtureReceipt> = emptyList(),
    val evalRows: List<EvalRow> = emptyList(),
    val evalProgress: String? = null,
) {
    val saved: SavedChecklist get() = checklists.firstOrNull { it.id == selectedId } ?: checklists.first()
    val checklist: Checklist get() = saved.checklist
    val values: Map<Field, String> get() = fields.mapValues { it.value.value }
    val exportRows: List<ExportRow> get() = exportRows(checklist, values, selected)
    val cloudConfigured: Boolean get() = FirebaseSetup.configured
    val cloudEvents: List<BoundaryEvent> get() = events.filter { it.leftDevice }

    /** Reviewed values plus every OCR row of the receipt: the markers that must never leave the device. */
    val receiptMarkers: List<String>
        get() = (fields.values.map { it.value } + rows.map { it.text })
            .filter { normalizeForMatch(it).length >= 4 }
            .distinct()

    /** Receipt markers found inside any payload that left the device. */
    val leakedValues: List<String>
        get() {
            val payloads = cloudEvents.map { normalizeForMatch(it.payload) }
            return receiptMarkers.filter { marker -> payloads.any { it.contains(normalizeForMatch(marker)) } }
        }

    /** Plain-text proof log for the submission write-up. */
    fun proofReport(): String = buildString {
        appendLine("Need-to-Know Android · data boundary log")
        appendLine("Network now: ${network.label}")
        appendLine("Cloud calls: ${cloudEvents.size} · on-device steps: ${events.size - cloudEvents.size}")
        appendLine("Receipt markers checked: ${receiptMarkers.size} · found in cloud payloads: ${leakedValues.size}")
        events.reversed().forEach { event ->
            appendLine()
            appendLine("${event.at} · ${if (event.leftDevice) "SENT TO CLOUD" else "stayed on device"} · ${event.channel}")
            appendLine("requested ${event.requestedMode} · SDK reported ${event.reportedSource} · ${event.durationMs} ms · network ${event.network}")
            appendLine(event.payload)
        }
    }
}

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val context get() = getApplication<Application>()
    private val store = LocalStore(application)
    private val ocr = LocalOcr()
    private val reader = OnDeviceReader(application)
    private val cloud = CloudChecklist(application)

    private val _state = MutableStateFlow(
        UiState(
            checklists = DemoData.bundled + store.checklists(),
            selectedId = DemoData.bundled.first().id,
            history = store.history(),
            network = readNetworkState(application),
        ),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = refreshNetwork()
        override fun onLost(network: Network) = refreshNetwork()
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = refreshNetwork()
    }

    init {
        context.getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(networkCallback)
        viewModelScope.launch {
            val fixtures = runCatching {
                withContext(Dispatchers.IO) {
                    parseManifest(context.assets.open("manifest.json").bufferedReader().use { it.readText() })
                }
            }.getOrDefault(emptyList())
            _state.update { it.copy(fixtures = fixtures) }
        }
        checkModel()
    }

    override fun onCleared() {
        context.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(networkCallback)
    }

    fun refreshNetwork() {
        _state.update { it.copy(network = readNetworkState(context)) }
    }

    // ---- Request ---------------------------------------------------------------------------

    fun selectChecklist(id: String) {
        _state.update { state ->
            val next = state.copy(selectedId = id, pendingContext = null, requestMessage = null, exportMessage = null)
            next.copy(selected = defaultSelection(next.checklist, next.fields), active = next.checklist.items.firstOrNull()?.field)
        }
    }

    fun updateDraft(text: String) = _state.update { it.copy(draft = text.take(2400), pendingContext = null, requestMessage = null) }

    fun reviewCloudRequest() {
        _state.update { state ->
            runCatching { createContext(state.draft) }.fold(
                onSuccess = { state.copy(pendingContext = it, requestMessage = null) },
                onFailure = { state.copy(pendingContext = null, requestMessage = it.message) },
            )
        }
    }

    fun previewPrompt(context: ChecklistContext): String = cloudPrompt(context)

    fun sendCloudRequest() {
        val request = _state.value.pendingContext ?: return
        launchBusy("Interpreting checklist in the cloud", onError = { error -> _state.update { it.copy(requestMessage = "Cloud interpretation failed: ${error.message}. Check Firebase and App Check setup, or choose fields manually.") } }) {
            val started = SystemClock.elapsedRealtime()
            val result = cloud.analyze(request)
            record(
                channel = "Cloud · Firebase AI Logic",
                requestedMode = "ONLY_IN_CLOUD · ${AppCheckSetup.PROVIDER}",
                reportedSource = result.source.toString(),
                leftDevice = true,
                payload = result.prompt,
                started = started,
            )
            val saved = SavedChecklist(
                id = UUID.randomUUID().toString(),
                checklist = result.checklist,
                source = "Cloud · Firebase AI Logic",
                requestText = request.content,
                savedAt = Instant.now().toString(),
            )
            store.saveChecklists(store.checklists() + saved)
            _state.update { it.copy(checklists = it.checklists + saved, pendingContext = null, draft = "", requestMessage = "Checklist cached for offline use.") }
            selectChecklist(saved.id)
        }
    }

    fun toggleManualField(field: Field) = _state.update {
        it.copy(manualFields = if (field in it.manualFields) it.manualFields - field else it.manualFields + field)
    }

    fun applyManualChecklist() {
        val fields = _state.value.manualFields
        if (fields.isEmpty()) return
        val saved = SavedChecklist(
            id = UUID.randomUUID().toString(),
            checklist = Checklist(
                title = "Custom request",
                items = Field.entries.filter { it in fields }.map { ChecklistItem(it, "", "Selected for this request.") },
            ),
            source = "Manual checklist",
            savedAt = Instant.now().toString(),
        )
        store.saveChecklists(store.checklists() + saved)
        _state.update { it.copy(checklists = it.checklists + saved, manualFields = emptySet(), requestMessage = "Manual checklist applied.") }
        selectChecklist(saved.id)
    }

    fun deleteChecklist(id: String) {
        if (DemoData.bundled.any { it.id == id }) return
        store.saveChecklists(store.checklists().filterNot { it.id == id })
        _state.update { it.copy(checklists = it.checklists.filterNot { saved -> saved.id == id }) }
        if (_state.value.selectedId == id) selectChecklist(DemoData.bundled.first().id)
    }

    // ---- Receipt ---------------------------------------------------------------------------

    fun loadSample(fixture: FixtureReceipt) = loadReceipt("Sample · ${fixture.id}.png") { Images.fromAsset(context, fixture.image) }

    fun loadFromUri(uri: Uri, name: String) = loadReceipt(name) { Images.fromUri(context, uri) }

    fun captureUri(): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", Images.captureFile(context))

    fun loadCapture() = loadReceipt("Camera photo") { Images.fromUri(context, Uri.fromFile(Images.captureFile(context))) }

    private fun loadReceipt(name: String, decode: suspend () -> Bitmap) {
        launchBusy("Opening receipt and reading text locally", onError = { error -> _state.update { it.copy(receiptMessage = "The receipt image could not be opened.") } }) {
            val image = decode()
            val started = SystemClock.elapsedRealtime()
            val rows = ocr.rows(image)
            record(
                channel = "On device · ML Kit text recognition",
                requestedMode = "Bundled offline model",
                reportedSource = "On device",
                leftDevice = false,
                payload = "Receipt image ${image.width}×${image.height} px → ${rows.size} text rows kept in memory.",
                started = started,
            )
            _state.update {
                it.copy(
                    receipt = image,
                    receiptName = name,
                    rows = rows,
                    fields = emptyMap(),
                    selected = emptySet(),
                    receiptMessage = if (rows.isEmpty()) "No text was recognized. Enter values manually." else null,
                    exportMessage = null,
                )
            }
        }
    }

    fun clearReceipt() = _state.update {
        it.copy(receipt = null, receiptName = "", rows = emptyList(), fields = emptyMap(), selected = emptySet(), receiptMessage = null)
    }

    // ---- Gemini Nano -----------------------------------------------------------------------

    fun checkModel() {
        viewModelScope.launch {
            val status = runCatching { reader.status() }.getOrNull()
            _state.update {
                it.copy(
                    modelStatus = describe(status),
                    nanoReady = status == OnDeviceModelStatus.AVAILABLE,
                    nanoDownloadable = status == OnDeviceModelStatus.DOWNLOADABLE,
                    nanoUnsupported = status == null || status == OnDeviceModelStatus.UNAVAILABLE,
                )
            }
        }
    }

    private fun describe(status: OnDeviceModelStatus?): String = when (status) {
        OnDeviceModelStatus.AVAILABLE -> "Gemini Nano ready on this device"
        OnDeviceModelStatus.DOWNLOADABLE -> "Gemini Nano can be downloaded"
        OnDeviceModelStatus.DOWNLOADING -> "Gemini Nano is downloading"
        OnDeviceModelStatus.UNAVAILABLE -> "Gemini Nano is not supported on this device"
        else -> "Gemini Nano status unknown"
    }

    fun prepareModel() {
        launchBusy("Preparing Gemini Nano", onError = { error -> _state.update { it.copy(modelStatus = "Gemini Nano could not be prepared", receiptMessage = error.message) } }) {
            reader.download().collect { status ->
                val text = when (status) {
                    is DownloadStatus.DownloadStarted -> "Downloading Gemini Nano · ${status.bytesToDownload / 1_000_000} MB"
                    is DownloadStatus.DownloadInProgress -> "Downloading Gemini Nano · ${status.totalBytesDownloaded / 1_000_000} MB done"
                    is DownloadStatus.DownloadCompleted -> "Gemini Nano downloaded"
                    is DownloadStatus.DownloadFailed -> "Gemini Nano download failed"
                    else -> "Preparing Gemini Nano"
                }
                _state.update { it.copy(modelStatus = text) }
            }
            runCatching { reader.warmUp() }
            checkModel()
        }
    }

    fun readWithNano() {
        val image = _state.value.receipt ?: return
        val checklist = _state.value.checklist
        launchBusy("Reading on device with Gemini Nano", onError = { error -> _state.update { it.copy(receiptMessage = "On-device reading didn’t complete (${error.message}). Use local OCR or enter values manually.") } }) {
            val started = SystemClock.elapsedRealtime()
            val result = reader.read(image, checklist)
            record(
                channel = "On device · Gemini Nano (Firebase AI Logic)",
                requestedMode = "ONLY_ON_DEVICE",
                reportedSource = result.source.toString(),
                leftDevice = false,
                payload = "${result.prompt}\n[receipt image ${image.width}×${image.height} px, processed on this device]\n\nModel output:\n${result.raw}",
                started = started,
            )
            _state.update { state ->
                val fields = state.fields.toMutableMap()
                for ((field, suggestion) in result.suggestions) {
                    val check = verifyValue(field, suggestion.value, state.rows)
                    fields[field] = FieldState(suggestion.value, check.status, check.rowIndex, check.conflictWith, suggestion.source)
                }
                val needsReview = result.suggestions.count { (field) -> fields[field]?.status != FieldStatus.VERIFIED }
                state.copy(
                    fields = fields,
                    selected = defaultSelection(state.checklist, fields),
                    active = state.checklist.items.firstOrNull()?.field,
                    nanoReady = true,
                    receiptMessage = when {
                        result.suggestions.isEmpty() -> "Gemini Nano found no clear matches. Enter the requested values manually."
                        needsReview > 0 -> "$needsReview value(s) need your review before sharing."
                        else -> "Every suggested value matched the receipt text. Check them before sharing."
                    },
                )
            }
        }
    }

    /** Fallback without a language model: label-based extraction from local OCR. */
    fun fillFromOcr() {
        _state.update { state ->
            val hits = parseReceiptText(state.rows)
            val fields = state.fields.toMutableMap()
            var filled = 0
            for ((field) in state.checklist.items) {
                val hit = hits[field] ?: continue
                fields[field] = FieldState(hit.value, FieldStatus.OCR_ONLY, hit.rowIndex, null, state.rows[hit.rowIndex].text)
                filled++
            }
            state.copy(
                fields = fields,
                selected = defaultSelection(state.checklist, fields),
                receiptMessage = if (filled == 0) "Local OCR found no labelled values for this request." else "Filled $filled value(s) from local OCR labels.",
            )
        }
    }

    // ---- Review and export -----------------------------------------------------------------

    fun editValue(field: Field, value: String) = _state.update { state ->
        val fields = state.fields + (field to FieldState(value.take(180), FieldStatus.MANUAL))
        state.copy(fields = fields, selected = if (value.isNotBlank()) state.selected + field else state.selected, active = field, exportMessage = null)
    }

    fun toggleSelected(field: Field) = _state.update {
        it.copy(selected = if (field in it.selected) it.selected - field else it.selected + field, active = field, exportMessage = null)
    }

    fun focus(field: Field) = _state.update { it.copy(active = field) }

    fun setRemember(remember: Boolean) = _state.update { it.copy(remember = remember) }

    /** Writes the export locally and returns a shareable content URI. */
    fun prepareExport(): Pair<Uri, String>? {
        val state = _state.value
        val rows = state.exportRows
        if (rows.isEmpty()) return null
        val file = File(context.cacheDir, "exports").apply { mkdirs() }.resolve("need-to-know-summary.html")
        file.writeText(exportHtml(state.checklist.title, rows))
        if (state.remember) {
            val entry = HistoryEntry(
                id = UUID.randomUUID().toString(),
                title = state.checklist.title,
                fields = rows.map { it.label },
                at = Instant.now().toString(),
                status = "Prepared for sharing",
            )
            val history = (listOf(entry) + state.history).take(30)
            store.saveHistory(history)
            _state.update { it.copy(history = history, exportMessage = "Summary prepared and recorded in local history.") }
        } else {
            _state.update { it.copy(exportMessage = "Summary prepared. Choose where to send it.") }
        }
        return FileProvider.getUriForFile(context, "${context.packageName}.files", file) to exportText(state.checklist.title, rows)
    }

    fun markSent(id: String) {
        val history = _state.value.history.map { if (it.id == id) it.copy(status = "Marked as sent") else it }
        store.saveHistory(history)
        _state.update { it.copy(history = history) }
    }

    fun clearHistory() {
        store.saveHistory(emptyList())
        _state.update { it.copy(history = emptyList()) }
    }

    // ---- Fixture evaluation ----------------------------------------------------------------

    /**
     * Runs every shared synthetic receipt and request through local OCR and, when available,
     * Gemini Nano, scored with the same rules as the Chrome benchmark.
     */
    fun runFixtureEvaluation() {
        val fixtures = _state.value.fixtures
        if (fixtures.isEmpty()) return
        _state.update { it.copy(evalRows = emptyList()) }
        launchBusy("Evaluating shared fixtures", onError = { error -> _state.update { it.copy(evalProgress = "Evaluation stopped: ${error.message}") } }) {
            val results = mutableListOf<EvalRow>()
            for (fixture in fixtures) {
                _state.update { it.copy(evalProgress = "Reading ${fixture.id}…") }
                val image = Images.fromAsset(context, fixture.image)
                val rows = ocr.rows(image)
                val ocrValues = parseReceiptText(rows).mapValues { it.value.value }
                for (request in fixture.requests) {
                    val expected = request.fields
                    val template = ocrValues.filterKeys { it in expected }
                    results += EvalRow(fixture.id, request.preset, "Local OCR + request fields", scoreExport(template, fixture.reference, expected))

                    val checklist = Checklist(request.preset, expected.map { ChecklistItem(it, request.text, "") })
                    val started = SystemClock.elapsedRealtime()
                    results += runCatching { reader.read(image, checklist) }.fold(
                        onSuccess = { result ->
                            val values = result.suggestions.mapValues { it.value.value }
                            val verified = result.suggestions.count { (field, suggestion) ->
                                verifyValue(field, suggestion.value, rows).status == FieldStatus.VERIFIED
                            }
                            EvalRow(
                                fixture.id, request.preset, "Gemini Nano on device",
                                scoreExport(values, fixture.reference, expected), verified,
                                SystemClock.elapsedRealtime() - started,
                            )
                        },
                        onFailure = { EvalRow(fixture.id, request.preset, "Gemini Nano on device", null, error = it.message ?: "failed") },
                    )
                    _state.update { it.copy(evalRows = results.toList()) }
                }
            }
            _state.update { it.copy(evalProgress = null) }
        }
    }

    // ---- Helpers ---------------------------------------------------------------------------

    private fun defaultSelection(checklist: Checklist, fields: Map<Field, FieldState>): Set<Field> =
        checklist.items.map { it.field }.filter { field ->
            val state = fields[field] ?: return@filter false
            state.value.isNotBlank() && state.status in setOf(FieldStatus.VERIFIED, FieldStatus.OCR_ONLY, FieldStatus.MANUAL)
        }.toSet()

    private fun record(channel: String, requestedMode: String, reportedSource: String, leftDevice: Boolean, payload: String, started: Long) {
        val network = readNetworkState(context)
        val event = BoundaryEvent(
            Instant.now(), channel, requestedMode, reportedSource, leftDevice, network.label, payload,
            SystemClock.elapsedRealtime() - started,
        )
        _state.update { it.copy(events = listOf(event) + it.events, network = network) }
    }

    private fun launchBusy(label: String, onError: (Throwable) -> Unit = {}, block: suspend () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(busy = label) }
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("NeedToKnow", "$label failed", error)
                onError(error)
            } finally {
                _state.update { it.copy(busy = null) }
            }
        }
    }
}
