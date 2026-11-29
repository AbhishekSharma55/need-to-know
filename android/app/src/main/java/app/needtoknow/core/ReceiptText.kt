package app.needtoknow.core

/** Pixel bounds in the coordinates of the bitmap that was recognized. */
data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val centerY: Int get() = (top + bottom) / 2
    fun union(other: Box) = Box(minOf(left, other.left), minOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom))
}

/** One line of local OCR text. After [groupRows], a full visual row of the receipt. */
data class OcrLine(val text: String, val box: Box?)

/**
 * Joins OCR lines that sit on the same visual row (for example "Final total" on the left and
 * "$86.40" on the right), so a value can be checked against the label printed beside it.
 */
fun groupRows(lines: List<OcrLine>): List<OcrLine> {
    val unplaced = lines.filter { it.box == null }
    val rows = mutableListOf<MutableList<OcrLine>>()
    for (line in lines.filter { it.box != null }.sortedBy { it.box!!.top }) {
        val box = line.box!!
        val row = rows.firstOrNull { members ->
            val span = members.mapNotNull { it.box }.reduce(Box::union)
            box.centerY in span.top..span.bottom && span.centerY in box.top..box.bottom
        }
        if (row != null) row += line else rows += mutableListOf(line)
    }
    return rows.map { members ->
        val ordered = members.sortedBy { it.box!!.left }
        OcrLine(ordered.joinToString(" ") { it.text.trim() }, ordered.mapNotNull { it.box }.reduce(Box::union))
    }.sortedBy { it.box!!.top } + unplaced
}

/** Same label vocabulary and order as receiptLabels in web/src/ocr-baseline.ts. */
private val receiptLabels: List<Pair<Field, String>> = listOf(
    Field.MERCHANT to "merchant|store|retailer|sold by",
    Field.PURCHASE_DATE to "purchase date|transaction date|receipt date|date",
    Field.PRODUCT to "product|item|description",
    Field.SUBTOTAL to "subtotal|sub total|sub-total",
    Field.TOTAL to "final total|total paid|amount paid|grand total|total",
    Field.ORDER_NUMBER to "order number|order reference|order #|purchase ref",
    Field.NAME to "customer name|customer|name",
    Field.ADDRESS to "address",
    Field.PAYMENT_DIGITS to "card ending",
    Field.PAYMENT_REFERENCE to "payment reference|payment ref|authorization|auth code",
)

private val strictMatchers = receiptLabels.map { (field, labels) ->
    field to Regex("^(?:$labels)\\s*:\\s*(.+)$", RegexOption.IGNORE_CASE)
}
private val labelMatchers = receiptLabels.map { (field, labels) ->
    field to Regex("^\\s*(?:$labels)(?![a-z])", RegexOption.IGNORE_CASE)
}

data class OcrHit(val value: String, val rowIndex: Int)

/** The "OCR + template" baseline: label-colon-value lines only, like parseReceiptText on the web. */
fun parseReceiptText(rows: List<OcrLine>): Map<Field, OcrHit> {
    val values = linkedMapOf<Field, OcrHit>()
    rows.forEachIndexed { index, row ->
        for ((field, pattern) in strictMatchers) {
            val match = pattern.find(row.text.trim())
            if (match != null && field !in values) values[field] = OcrHit(match.groupValues[1].trim(), index)
        }
    }
    return values
}

private fun labelledValue(text: String): Pair<Field, String>? {
    for ((field, pattern) in labelMatchers) {
        val match = pattern.find(text) ?: continue
        val value = text.substring(match.range.last + 1).trimStart().removePrefix(":").trim()
        return field to value
    }
    return null
}

fun normalizeForMatch(value: String): String = value.lowercase().filter(Char::isLetterOrDigit)

enum class FieldStatus {
    /** The value appears in local OCR text on a row compatible with the field. */
    VERIFIED,
    /** Filled from local OCR labels without a language model. */
    OCR_ONLY,
    /** The value appears only on a row labelled as a different field, e.g. the subtotal. */
    CONFLICT,
    /** No complete value on a matching labelled row could be verified. */
    NOT_FOUND,
    /** Typed or edited by the person. */
    MANUAL,
}

data class Verification(val status: FieldStatus, val rowIndex: Int?, val conflictWith: Field?)

/**
 * Checks a model-proposed value against local OCR instead of trusting the model's own quoted
 * line. Values that cannot be located, or that sit on another field's row, go to review.
 */
fun verifyValue(field: Field, value: String, rows: List<OcrLine>): Verification {
    val target = normalizedValue(value)
    if (target.isEmpty()) return Verification(FieldStatus.NOT_FOUND, null, null)
    var conflict: Verification? = null
    var unlabelledIndex: Int? = null
    rows.forEachIndexed { index, row ->
        val labelled = labelledValue(row.text)
        if (normalizedValue(labelled?.second ?: row.text) != target) return@forEachIndexed
        val label = labelled?.first
        if (label == field || (label == null && field == Field.MERCHANT && index == 0)) {
            return Verification(FieldStatus.VERIFIED, index, null)
        }
        if (label == null) {
            if (unlabelledIndex == null) unlabelledIndex = index
        } else if (conflict == null) {
            conflict = Verification(FieldStatus.CONFLICT, index, label)
        }
    }
    return conflict ?: Verification(FieldStatus.NOT_FOUND, unlabelledIndex, null)
}

fun normalizedValue(value: String): String = value.trim().replace(Regex("\\s+"), " ").lowercase()

data class ExportScore(val extra: List<Field>, val missing: List<Field>, val incorrect: List<Field>) {
    val exact: Boolean get() = extra.isEmpty() && missing.isEmpty() && incorrect.isEmpty()
}

/** Same scoring as scoreExport in web/src/ocr-baseline.ts. */
fun scoreExport(actual: Map<Field, String>, reference: Map<Field, String>, expected: List<Field>): ExportScore {
    val (extra, missing) = compareFields(actual.keys, expected)
    val incorrect = expected.filter { field ->
        val value = actual[field]
        val target = reference[field]
        value != null && target != null && normalizedValue(value) != normalizedValue(target)
    }
    return ExportScore(extra, missing, incorrect)
}
