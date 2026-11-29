package app.needtoknow.core

import java.time.Instant
import java.util.UUID

enum class CloudOutcome(val label: String) {
    PENDING("Cloud attempt in progress"),
    SUCCEEDED("Cloud response confirmed"),
    FAILED("Cloud attempt failed"),
    CANCELLED("Cloud attempt cancelled"),
}

data class ReceiptMatches(val checked: Int = 0, val matched: Int = 0)

/** Keeps counts and inference metadata only, never request text or a model's receipt output. */
data class BoundaryEvent(
    val at: Instant,
    val channel: String,
    val requestedMode: String,
    val reportedSource: String,
    val network: String,
    val details: String,
    val durationMs: Long,
    val cloudOutcome: CloudOutcome? = null,
    val receiptMatches: ReceiptMatches = ReceiptMatches(),
    val id: String = UUID.randomUUID().toString(),
) {
    val statusLabel: String get() = cloudOutcome?.label ?: "Stayed on device"
}

fun checkReceiptMatches(prompt: String, receiptValues: Iterable<String>): ReceiptMatches {
    val normalizedPrompt = normalizeForMatch(prompt)
    val markers = receiptValues.map(::normalizeForMatch).filter { it.length >= 4 }.distinct()
    return ReceiptMatches(markers.size, markers.count(normalizedPrompt::contains))
}

fun buildProofReport(network: String, events: List<BoundaryEvent>): String = buildString {
    appendLine("Need-to-Know Android · data boundary log")
    appendLine("Network now: $network")
    val cloud = events.filter { it.cloudOutcome != null }
    appendLine("Cloud attempts: ${cloud.size} · confirmed responses: ${cloud.count { it.cloudOutcome == CloudOutcome.SUCCEEDED }} · on-device steps: ${events.size - cloud.size}")
    appendLine("Receipt values checked in cloud requests: ${cloud.sumOf { it.receiptMatches.checked }} · matches: ${cloud.sumOf { it.receiptMatches.matched }}")
    events.asReversed().forEach { event ->
        appendLine()
        appendLine("${event.at} · ${event.statusLabel} · ${event.channel}")
        appendLine("requested ${event.requestedMode} · SDK reported ${event.reportedSource} · ${event.durationMs} ms · network ${event.network}")
        appendLine(event.details)
    }
}
