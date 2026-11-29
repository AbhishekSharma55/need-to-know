package app.needtoknow.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.PersistableBundle
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.needtoknow.core.BoundaryEvent
import app.needtoknow.core.Box as PixelBox
import app.needtoknow.core.CloudOutcome
import app.needtoknow.core.Field
import app.needtoknow.core.FieldStatus
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val Ink = Color(0xFF18232B)
private val Muted = Color(0xFF485764)
private val Teal = Color(0xFF1F6B5F)
private val Amber = Color(0xFF9A5B00)
private val Danger = Color(0xFFB3261E)
private val Highlight = Color(0xFFE8A317)

private val colors = lightColorScheme(
    primary = Teal,
    onPrimary = Color.White,
    secondaryContainer = Color(0xFFD7ECE7),
    onSecondaryContainer = Ink,
    surface = Color(0xFFFBFCFC),
    background = Color(0xFFF3F6F6),
    onSurface = Ink,
)

private enum class Tab(val label: String, val glyph: String) { PREPARE("Prepare", "✓"), PROOF("Proof", "⛨"), HISTORY("History", "☰") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NeedToKnowApp(viewModel: AppViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.PREPARE) }

    MaterialTheme(colorScheme = colors) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Need-to-Know", fontWeight = FontWeight.SemiBold) },
                    actions = { NetworkPill(state) },
                )
            },
            bottomBar = {
                NavigationBar {
                    Tab.entries.forEach { item ->
                        NavigationBarItem(
                            selected = tab == item,
                            onClick = { tab = item },
                            icon = { Text(item.glyph, fontSize = 20.sp) },
                            label = { Text(item.label) },
                        )
                    }
                }
            },
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize()) {
                state.busy?.let { busy ->
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(busy, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium, color = Muted)
                }
                when (tab) {
                    Tab.PREPARE -> PrepareTab(state, viewModel)
                    Tab.PROOF -> ProofTab(state, viewModel)
                    Tab.HISTORY -> HistoryTab(state, viewModel)
                }
            }
        }
    }
}

@Composable
private fun NetworkPill(state: UiState) {
    val offline = !state.network.online
    Row(
        Modifier.padding(end = 12.dp).clip(RoundedCornerShape(50)).background(if (offline) Color(0xFFE6F1EE) else Color(0xFFFFF1DC))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (offline) Teal else Amber))
        Spacer(Modifier.width(6.dp))
        Text(state.network.label, style = MaterialTheme.typography.labelMedium)
    }
}

// ---- Prepare -------------------------------------------------------------------------------

@Composable
private fun PrepareTab(state: UiState, viewModel: AppViewModel) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { RequestSection(state, viewModel) }
        item { ReceiptSection(state, viewModel) }
        item { ReviewSection(state, viewModel) }
        item { ExportSection(state, viewModel) }
    }
}

@Composable
private fun SectionCard(step: String, title: String, subtitle: String? = null, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(step.uppercase(), style = MaterialTheme.typography.labelSmall, color = Teal, fontWeight = FontWeight.Bold)
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Muted) }
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RequestSection(state: UiState, viewModel: AppViewModel) {
    var showNew by rememberSaveable { mutableStateOf(false) }
    val busy = state.busy != null
    SectionCard("Step 1", "Choose a request", "Checklists are stored on this phone, so they work offline.") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            state.checklists.forEach { saved ->
                FilterChip(
                    selected = saved.id == state.selectedId,
                    onClick = { viewModel.selectChecklist(saved.id) },
                    enabled = !busy,
                    label = { Text(saved.checklist.title) },
                )
            }
        }
        val saved = state.saved
        Surface(color = Color(0xFFF1F5F4), shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(saved.source, style = MaterialTheme.typography.labelMedium, color = Teal)
                if (saved.requestText.isNotBlank()) Text("“${saved.requestText}”", style = MaterialTheme.typography.bodySmall, color = Muted)
                saved.checklist.items.forEach { item ->
                    Text("• ${item.field.label}" + if (item.evidence.isNotBlank()) " — request says “${item.evidence}”" else "", style = MaterialTheme.typography.bodyMedium)
                }
                saved.checklist.questions.forEach { Text("? $it", style = MaterialTheme.typography.bodySmall, color = Amber) }
                if (saved.source != "Sample checklist") {
                    TextButton(onClick = { viewModel.deleteChecklist(saved.id) }, enabled = !busy) { Text("Remove this checklist") }
                }
            }
        }
        TextButton(onClick = { showNew = !showNew }) { Text(if (showNew) "Hide new request" else "New request…") }
        if (showNew) {
            OutlinedTextField(
                value = state.draft,
                onValueChange = viewModel::updateDraft,
                label = { Text("Recipient’s request") },
                placeholder = { Text("Paste just the instructions you are comfortable sharing.") },
                minLines = 3,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(onClick = viewModel::reviewCloudRequest, enabled = !busy && state.draft.isNotBlank()) {
                Text("Review cloud request")
            }
            state.pendingContext?.let { context ->
                Text("Cloud prompt preview", fontWeight = FontWeight.SemiBold)
                Text("This exact text is the only thing sent to Firebase AI Logic. No receipt data is included.", style = MaterialTheme.typography.bodySmall, color = Muted)
                MonoBlock(viewModel.previewPrompt(context))
                Button(
                    onClick = viewModel::sendCloudRequest,
                    enabled = !busy && state.cloudConfigured && state.network.online,
                ) { Text("Send to Gemini (cloud)") }
                when {
                    !state.cloudConfigured -> Hint("Add Firebase settings to android/local.properties to enable cloud inference.")
                    !state.network.online -> Hint("You are offline. Use a cached checklist or choose fields manually.")
                }
            }
            Text("Or choose fields manually", fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field.entries.forEach { field ->
                    FilterChip(selected = field in state.manualFields, onClick = { viewModel.toggleManualField(field) }, label = { Text(field.label) })
                }
            }
            OutlinedButton(onClick = viewModel::applyManualChecklist, enabled = !busy && state.manualFields.isNotEmpty()) {
                Text("Apply manual checklist")
            }
        }
        state.requestMessage?.let { Hint(it) }
    }
}

@Composable
private fun ReceiptSection(state: UiState, viewModel: AppViewModel) {
    val context = LocalContext.current
    val busy = state.busy != null
    var samplesOpen by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.loadFromUri(uri, displayName(context, uri))
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        if (saved) viewModel.loadCapture()
    }

    SectionCard("Step 2", "Add the receipt", "The original stays on this phone. Text is read locally with ML Kit and Gemini Nano.") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            Button(onClick = { camera.launch(viewModel.captureUri()) }, enabled = !busy) { Text("Take photo") }
            OutlinedButton(
                onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                enabled = !busy,
            ) { Text("Choose image") }
            Box {
                OutlinedButton(onClick = { samplesOpen = true }, enabled = !busy && state.fixtures.isNotEmpty()) { Text("Synthetic sample") }
                DropdownMenu(expanded = samplesOpen, onDismissRequest = { samplesOpen = false }) {
                    state.fixtures.forEach { fixture ->
                        DropdownMenuItem(
                            text = { Text("${fixture.id} · ${fixture.layout}") },
                            onClick = { samplesOpen = false; viewModel.loadSample(fixture) },
                        )
                    }
                }
            }
        }

        state.receipt?.let { image ->
            Text("${state.receiptName} · ${state.rows.size} text rows read on device", style = MaterialTheme.typography.labelMedium, color = Muted)
            val highlight = state.active?.let { state.fields[it]?.rowIndex }?.let { state.rows.getOrNull(it)?.box }
            ReceiptImage(image, highlight)
        }

        Surface(color = Color(0xFFF1F5F4), shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(state.modelStatus, fontWeight = FontWeight.Medium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    if (state.nanoDownloadable) {
                        OutlinedButton(onClick = viewModel::prepareModel, enabled = !busy) { Text("Download Gemini Nano") }
                    }
                    val canRead = !busy && state.receipt != null && state.checklist.items.isNotEmpty()
                    if (state.nanoUnsupported) {
                        Button(onClick = viewModel::fillFromOcr, enabled = !busy && state.rows.isNotEmpty()) { Text("Fill from local OCR") }
                        OutlinedButton(onClick = viewModel::readWithNano, enabled = canRead) { Text("Try Gemini Nano") }
                    } else {
                        Button(onClick = viewModel::readWithNano, enabled = canRead) { Text("Read with Gemini Nano") }
                        OutlinedButton(onClick = viewModel::fillFromOcr, enabled = !busy && state.rows.isNotEmpty()) { Text("Fill from local OCR") }
                    }
                }
            }
        }
        state.receiptMessage?.let { Hint(it) }
    }
}

@Composable
private fun ReceiptImage(image: Bitmap, highlight: PixelBox?) {
    val bitmap = remember(image) { image.asImageBitmap() }
    Image(
        bitmap = bitmap,
        contentDescription = "Receipt on this device",
        contentScale = ContentScale.FillBounds,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(image.width.toFloat() / image.height)
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, Color(0xFFCCD6DD), RoundedCornerShape(8.dp))
            .drawWithContent {
                drawContent()
                if (highlight != null) {
                    val sx = size.width / image.width
                    val sy = size.height / image.height
                    val topLeft = Offset(highlight.left * sx - 4, highlight.top * sy - 4)
                    val box = Size((highlight.right - highlight.left) * sx + 8, (highlight.bottom - highlight.top) * sy + 8)
                    drawRect(Highlight.copy(alpha = 0.22f), topLeft, box)
                    drawRect(Highlight, topLeft, box, style = Stroke(width = 3.dp.toPx()))
                }
            },
    )
}

@Composable
private fun ReviewSection(state: UiState, viewModel: AppViewModel) {
    val busy = state.busy != null
    SectionCard("Step 3", "Review requested fields", "${state.checklist.title} · only these fields can be exported.") {
        if (state.checklist.items.isEmpty()) {
            Hint("This checklist has no fields. Answer its questions or choose fields manually.")
        }
        state.checklist.items.forEach { item ->
            val field = item.field
            val fieldState = state.fields[field]
            val active = state.active == field
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (active) Color(0xFFFFF7E6) else Color.Transparent)
                    .clickable { viewModel.focus(field) }
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = field in state.selected, onCheckedChange = { viewModel.toggleSelected(field) }, enabled = !busy)
                    Text(field.label, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    fieldState?.let { StatusChip(it) }
                }
                OutlinedTextField(
                    value = fieldState?.value.orEmpty(),
                    onValueChange = { viewModel.editValue(field, it) },
                    placeholder = { Text("Check the receipt") },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (item.note.isNotBlank()) Text(item.note, style = MaterialTheme.typography.bodySmall, color = Muted)
                if (item.evidence.isNotBlank()) Text("Request says “${item.evidence}”", style = MaterialTheme.typography.bodySmall, color = Muted)
                fieldState?.aiSource?.let { Text("Read from “$it”", style = MaterialTheme.typography.bodySmall, color = Muted) }
                fieldState?.let { reviewPrompt(it) }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Amber) }
            }
            HorizontalDivider()
        }
    }
}

private fun reviewPrompt(state: FieldState): String? = when (state.status) {
    FieldStatus.CONFLICT -> "This value appears on the ${state.conflictWith?.label ?: "another field’s"} line. Check it before including it."
    FieldStatus.NOT_FOUND -> "The receipt text did not confirm this complete value for this field. Check it before including it."
    else -> null
}

@Composable
private fun StatusChip(state: FieldState) {
    val (text, color) = when (state.status) {
        FieldStatus.VERIFIED -> "Matches receipt text" to Teal
        FieldStatus.OCR_ONLY -> "From local OCR" to Teal
        FieldStatus.CONFLICT -> "Check: similar value" to Amber
        FieldStatus.NOT_FOUND -> "Check: unverified" to Danger
        FieldStatus.MANUAL -> "Entered by you" to Muted
    }
    Text(
        text,
        color = color,
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.border(1.dp, color, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
private fun ExportSection(state: UiState, viewModel: AppViewModel) {
    val context = LocalContext.current
    val rows = state.exportRows
    val omitted = state.checklist.items.map { it.field }.filter { field -> rows.none { it.field == field } }
    SectionCard("Step 4", "Share your copy", "A new summary is rendered on this phone from the fields you kept.") {
        Surface(shape = RoundedCornerShape(12.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFCCD6DD))) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Prepared with Need-to-Know", style = MaterialTheme.typography.labelSmall, color = Muted)
                Text(state.checklist.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (rows.isEmpty()) Text("Select and fill a field to preview it.", color = Muted)
                rows.forEach { row ->
                    Row {
                        Text(row.label, color = Muted, modifier = Modifier.weight(1f))
                        Text(row.value, modifier = Modifier.weight(1.4f))
                    }
                }
            }
        }
        if (omitted.isNotEmpty()) Text("Omitted from the copy: ${omitted.joinToString { it.label }}.", style = MaterialTheme.typography.bodySmall, color = Amber)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().toggleable(value = state.remember, role = Role.Switch, onValueChange = viewModel::setRemember),
        ) {
            Switch(checked = state.remember, onCheckedChange = null)
            Spacer(Modifier.width(8.dp))
            Text("Record in local history")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    viewModel.prepareExport()?.let { (uri, text) -> share(context, uri, text, state.checklist.title) }
                },
                enabled = state.busy == null && rows.isNotEmpty(),
            ) { Text("Share summary") }
            OutlinedButton(
                onClick = {
                    viewModel.prepareCopy()?.let { text -> copy(context, "Need-to-Know summary", text, sensitive = true) }
                },
                enabled = state.busy == null && rows.isNotEmpty(),
            ) { Text("Copy text") }
        }
        state.exportMessage?.let { Hint(it) }
    }
}

// ---- Proof ---------------------------------------------------------------------------------

@Composable
private fun ProofTab(state: UiState, viewModel: AppViewModel) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            SectionCard("Data boundary", "Inference activity", "Shows cloud attempts and completed on-device steps. The report contains counts and inference details.") {
                Metric("Network now", state.network.label)
                val cloud = state.cloudEvents
                Metric("Cloud attempts", cloud.size.toString())
                Metric("Confirmed cloud responses", cloud.count { it.cloudOutcome == CloudOutcome.SUCCEEDED }.toString())
                Metric("On-device steps", (state.events.size - cloud.size).toString())
                val checked = cloud.sumOf { it.receiptMatches.checked }
                val matched = cloud.sumOf { it.receiptMatches.matched }
                Metric(
                    "Receipt values matched in cloud requests",
                    if (checked == 0) "No values checked" else "$matched of $checked checked",
                    if (matched == 0) Teal else Danger,
                )
                Metric("Gemini Nano", state.modelStatus)
                val context = LocalContext.current
                OutlinedButton(onClick = { copy(context, "Need-to-Know proof log", state.proofReport()) }, enabled = state.events.isNotEmpty()) {
                    Text("Copy proof report")
                }
            }
        }
        items(state.events, key = { it.id }) { event -> EventCard(event) }
        item { EvaluationCard(state, viewModel) }
    }
}

@Composable
private fun Metric(label: String, value: String, color: Color = Ink) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, color = Muted, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, color = color, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun EventCard(event: BoundaryEvent) {
    var open by remember { mutableStateOf(false) }
    val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault()).format(event.at)
    val cloud = event.cloudOutcome != null
    Card(
        colors = CardDefaults.cardColors(containerColor = if (cloud) Color(0xFFFFF7E6) else Color(0xFFEAF4F1)),
        modifier = Modifier.fillMaxWidth().clickable { open = !open },
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(event.statusLabel, color = if (cloud) Amber else Teal, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Text(event.channel, fontWeight = FontWeight.SemiBold)
            Text("$time · requested ${event.requestedMode} · SDK reported ${event.reportedSource} · ${event.durationMs} ms", style = MaterialTheme.typography.bodySmall, color = Muted)
            Text("Network: ${event.network}", style = MaterialTheme.typography.bodySmall, color = Muted)
            Text(if (open) "Hide details" else "Show details", color = Teal, style = MaterialTheme.typography.labelMedium)
            if (open) MonoBlock(event.details)
        }
    }
}

@Composable
private fun EvaluationCard(state: UiState, viewModel: AppViewModel) {
    val context = LocalContext.current
    SectionCard(
        "Evidence",
        "Shared fixture evaluation",
        "Runs the ${state.fixtures.size} synthetic receipts from fixtures/receipts through local OCR and Gemini Nano, scored like the Chrome benchmark.",
    ) {
        Button(onClick = viewModel::runFixtureEvaluation, enabled = state.busy == null && state.fixtures.isNotEmpty()) { Text("Run evaluation") }
        state.evalProgress?.let { Hint(it) }
        if (state.evalRows.isNotEmpty()) {
            state.evalRows.groupBy { it.method }.forEach { (method, rows) ->
                val scored = rows.mapNotNull { it.score }
                Text(method, fontWeight = FontWeight.SemiBold)
                if (scored.isEmpty()) {
                    Metric("Exact outputs", "Not run")
                    Hint("Gemini Nano was unavailable for every case: ${rows.first().error}")
                    HorizontalDivider()
                    return@forEach
                }
                Metric("Exact outputs", "${scored.count { it.exact }} / ${scored.size}" + if (scored.size < rows.size) " (${rows.size - scored.size} failed)" else "")
                Metric("Missing · incorrect · extra", "${scored.sumOf { it.missing.size }} · ${scored.sumOf { it.incorrect.size }} · ${scored.sumOf { it.extra.size }}")
                if (method.startsWith("Gemini")) {
                    Metric("Values matched in OCR text", rows.sumOf { it.verified }.toString())
                    val timed = rows.filter { it.score != null }
                    if (timed.isNotEmpty()) Metric("Median latency", "${timed.map { it.durationMs }.sorted()[timed.size / 2]} ms")
                    rows.filter { it.error != null }.forEach { Hint("${it.receipt}/${it.request}: ${it.error}") }
                }
                HorizontalDivider()
            }
            evalLines(state).forEach { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp) }
            OutlinedButton(onClick = { copy(context, "Need-to-Know evaluation", evalReport(state)) }) { Text("Copy results") }
        }
    }
}

private fun evalLines(state: UiState): List<String> = state.evalRows.map { row ->
    val score = row.score
    val result = if (score == null) "error" else if (score.exact) "exact" else "missing ${score.missing.size} incorrect ${score.incorrect.size} extra ${score.extra.size}"
    "${row.receipt.padEnd(10)}${row.request.padEnd(14)}${if (row.method.startsWith("Gemini")) "Nano" else "OCR "} $result"
}

private fun evalReport(state: UiState): String = buildString {
    appendLine("receipt,request,method,exact,missing,incorrect,extra,ocr_matched,duration_ms,error")
    state.evalRows.forEach { row ->
        val score = row.score
        appendLine(
            listOf(
                row.receipt, row.request, row.method, score?.exact ?: "", score?.missing?.joinToString(";") { it.id } ?: "",
                score?.incorrect?.joinToString(";") { it.id } ?: "", score?.extra?.joinToString(";") { it.id } ?: "",
                row.verified, row.durationMs, row.error?.replace(",", " ") ?: "",
            ).joinToString(","),
        )
    }
}

// ---- History -------------------------------------------------------------------------------

@Composable
private fun HistoryTab(state: UiState, viewModel: AppViewModel) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            SectionCard("Disclosure history", "Saved on this phone only", "Turn on “Record in local history” before sharing to keep a note of which fields you disclosed.") {
                if (state.history.isEmpty()) Text("No exports recorded yet.", color = Muted)
                else OutlinedButton(onClick = viewModel::clearHistory) { Text("Clear history") }
            }
        }
        items(state.history, key = { it.id }) { entry ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(entry.title, fontWeight = FontWeight.SemiBold)
                    Text(entry.fields.joinToString(" · "))
                    val time = runCatching {
                        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault()).format(java.time.Instant.parse(entry.at))
                    }.getOrDefault(entry.at)
                    Text("$time · ${entry.status}", style = MaterialTheme.typography.bodySmall, color = Muted)
                    if (entry.status != "Marked as sent") TextButton(onClick = { viewModel.markSent(entry.id) }) { Text("Mark as sent") }
                }
            }
        }
    }
}

// ---- Small pieces --------------------------------------------------------------------------

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = Muted)
}

@Composable
private fun MonoBlock(text: String) {
    Text(
        text,
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color(0xFF17242B)).padding(10.dp),
        color = Color(0xFFE5EEF0),
    )
}

private fun displayName(context: Context, uri: Uri): String =
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    } ?: "Imported image"

private fun share(context: Context, uri: Uri, text: String, title: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/html"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TEXT, text)
        putExtra(Intent.EXTRA_SUBJECT, "$title · Shared summary")
        clipData = ClipData.newRawUri("", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Share summary"))
}

private fun copy(context: Context, label: String, text: String, sensitive: Boolean = false) {
    val clip = ClipData.newPlainText(label, text)
    if (sensitive) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
}
