package app.needtoknow.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.Instant

/** Mirrors web/src/workspace.test.ts and web/src/ocr-baseline.test.ts, plus Android OCR checks. */
class WorkspaceTest {
    private val everyField = Field.entries.toSet()

    @Test
    fun `the two requests export different field allowlists from the same receipt`() {
        assertEquals(
            listOf(Field.MERCHANT, Field.PURCHASE_DATE, Field.TOTAL),
            exportRows(DemoData.reimbursement, DemoData.receipt, everyField).map { it.field },
        )
        assertEquals(
            listOf(Field.PRODUCT, Field.PURCHASE_DATE, Field.ORDER_NUMBER),
            exportRows(DemoData.warranty, DemoData.receipt, everyField).map { it.field },
        )
    }

    @Test
    fun `the export excludes unchecked, empty, and unrequested values`() {
        val values = DemoData.receipt + (Field.ORDER_NUMBER to " ")
        val rows = exportRows(DemoData.warranty, values, listOf(Field.ORDER_NUMBER, Field.ADDRESS, Field.PURCHASE_DATE))
        assertEquals(listOf(Field.PURCHASE_DATE), rows.map { it.field })
        val html = exportHtml(DemoData.warranty.title, rows)
        for (field in listOf(Field.NAME, Field.ADDRESS, Field.PAYMENT_DIGITS, Field.PAYMENT_REFERENCE, Field.ORDER_NUMBER)) {
            assertFalse(html.contains(DemoData.receipt.getValue(field)))
        }
    }

    @Test
    fun `reviewed values and titles are treated as text in the rendered export`() {
        val rows = exportRows(DemoData.warranty, mapOf(Field.PRODUCT to "<script>alert(1)</script>"), listOf(Field.PRODUCT))
        val html = exportHtml("<img src=x onerror=alert(1)>", rows)
        assertFalse(html.contains("<script>"))
        assertFalse(html.contains("<img"))
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"))
    }

    @Test
    fun `the export document matches the Chrome workspace byte for byte`() {
        val rows = exportRows(DemoData.reimbursement, DemoData.receipt, everyField)
        val expected = "<!doctype html><html lang=\"en\"><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
            "<title>Work reimbursement · Shared summary</title><style>body{font:16px system-ui;max-width:40rem;margin:3rem auto;padding:0 1.5rem;color:#18232b}" +
            "dt{color:#485764}dd{margin:0}dl div{display:grid;grid-template-columns:1fr 1.4fr;gap:1rem;padding:.9rem 0;border-bottom:1px solid #ccd6dd}" +
            "small{color:#485764}</style><main><small>Prepared with Need-to-Know</small><h1>Work reimbursement</h1>" +
            "<p>Receipt details selected by the sender.</p><dl><div><dt>Merchant</dt><dd>Fieldwork Supply</dd></div>" +
            "<div><dt>Purchase date</dt><dd>Nov 22, 2026</dd></div><div><dt>Final total</dt><dd>$86.40</dd></div></dl></main></html>"
        assertEquals(expected, exportHtml(DemoData.reimbursement.title, rows))
    }

    @Test
    fun `the cloud prompt serializes only approved context fields`() {
        val prompt = cloudPrompt(createContext(DemoData.WARRANTY_REQUEST))
        assertTrue(prompt.contains(DemoData.WARRANTY_REQUEST))
        for (value in DemoData.receipt.values) assertFalse(value, prompt.contains(value))
        assertTrue(prompt.endsWith("{\"kind\":\"request\",\"content\":\"${DemoData.WARRANTY_REQUEST}\"}"))
        assertThrows(IllegalArgumentException::class.java) { createContext("   ") }
        assertThrows(IllegalArgumentException::class.java) { createContext("x".repeat(2401)) }
    }

    @Test
    fun `cloud checklist keeps supported fields with verbatim evidence and drops duplicates`() {
        val result = parseChecklist(
            """{"title":"Warranty","items":[
                {"field":"orderNumber","evidence":"original order reference","note":"The order identifier."},
                {"field":"orderNumber","evidence":"purchase date","note":"Duplicate."},
                {"field":"address","evidence":"shipping address","note":"Invented."},
                {"field":"ssn","evidence":"Provide what you bought","note":"Unknown field."}],
              "questions":["Ask whether an itemized receipt is required."]}""",
            createContext(DemoData.WARRANTY_REQUEST),
        )
        assertEquals(listOf(Field.ORDER_NUMBER), result.items.map { it.field })
        assertEquals(1, result.questions.size)
    }

    @Test
    fun `receipt inference cannot return an unrequested field or a value unsupported by its quoted line`() {
        val result = parseSuggestions(
            """{"orderNumber":{"value":"FW-82419","source":"Order number: FW-82419"},
                "product":{"value":"Wireless Headphones","source":"Studio Speakers"},
                "address":{"value":"462 Example Avenue","source":"462 Example Avenue"}}""",
            DemoData.warranty,
        )
        assertEquals(listOf(Field.ORDER_NUMBER), result.keys.toList())
    }

    @Test
    fun `nano output wrapped in prose or code fences still parses`() {
        val fenced = "```json\n{\"total\":{\"value\":\"$86.40\",\"source\":\"Final total: $86.40\"}}\n```"
        assertEquals("$86.40", parseSuggestions(fenced, DemoData.reimbursement)[Field.TOTAL]?.value)
        val prose = "Here is the JSON: {\"merchant\":{\"value\":\"Fieldwork Supply\",\"source\":\"Fieldwork Supply\"}} Done."
        assertEquals("Fieldwork Supply", parseSuggestions(prose, DemoData.reimbursement)[Field.MERCHANT]?.value)
    }

    @Test
    fun `an order reference does not authorize exporting a payment reference`() {
        val result = parseChecklist(
            """{"items":[{"field":"paymentReference","evidence":"order reference to match the card entry","note":"Match."}],"questions":[]}""",
            createContext("Use the order reference to match the card entry."),
        )
        assertTrue(result.items.isEmpty())
        assertEquals(PAYMENT_REFERENCE_CLARIFICATION, result.questions.single())
    }

    @Test
    fun `accepts an explicit payment authorization reference`() {
        val result = parseChecklist(
            """{"items":[{"field":"paymentReference","evidence":"payment authorization code","note":"Include it."}],"questions":[]}""",
            createContext("Include the payment authorization code."),
        )
        assertEquals(listOf(Field.PAYMENT_REFERENCE), result.items.map { it.field })
    }

    @Test
    fun `the comparator counts excess and missing fields separately`() {
        val result = compareFields(
            listOf(Field.MERCHANT, Field.PURCHASE_DATE, Field.TOTAL),
            listOf(Field.PRODUCT, Field.PURCHASE_DATE, Field.ORDER_NUMBER),
        )
        assertEquals(listOf(Field.MERCHANT, Field.TOTAL), result.extra)
        assertEquals(listOf(Field.PRODUCT, Field.ORDER_NUMBER), result.missing)
    }

    @Test
    fun `extracts the total and order reference separately from similar private fields`() {
        val rows = listOf("Store: Fieldwork Supply", "Subtotal: $80.00", "Amount paid: $86.40", "Authorization: AUTH-717930", "Order #: FW-82419")
            .map { OcrLine(it, null) }
        val values = parseReceiptText(rows)
        assertEquals("$86.40", values[Field.TOTAL]?.value)
        assertEquals("FW-82419", values[Field.ORDER_NUMBER]?.value)
        assertEquals("$80.00", values[Field.SUBTOTAL]?.value)
        assertEquals("AUTH-717930", values[Field.PAYMENT_REFERENCE]?.value)
    }

    @Test
    fun `scores wrong values separately from omissions and extra disclosures`() {
        val score = scoreExport(
            mapOf(Field.TOTAL to "$8.64", Field.ADDRESS to "462 Example Avenue"),
            mapOf(Field.TOTAL to "$86.40", Field.MERCHANT to "Fieldwork Supply"),
            listOf(Field.TOTAL, Field.MERCHANT),
        )
        assertEquals(listOf(Field.ADDRESS), score.extra)
        assertEquals(listOf(Field.MERCHANT), score.missing)
        assertEquals(listOf(Field.TOTAL), score.incorrect)
    }

    @Test
    fun `labels and values printed apart on one row are joined`() {
        val rows = groupRows(
            listOf(
                OcrLine("$86.40", Box(600, 402, 700, 430)),
                OcrLine("Final total", Box(40, 400, 200, 432)),
                OcrLine("Subtotal", Box(40, 350, 180, 380)),
                OcrLine("$80.00", Box(600, 352, 700, 378)),
            ),
        )
        assertEquals(listOf("Subtotal $80.00", "Final total $86.40"), rows.map { it.text })
    }

    @Test
    fun `a model value on the subtotal row is flagged instead of trusted`() {
        val rows = listOf("Fieldwork Supply", "Subtotal: $80.00", "Final total: $86.40").map { OcrLine(it, null) }
        assertEquals(FieldStatus.VERIFIED, verifyValue(Field.TOTAL, "$86.40", rows).status)
        assertEquals(FieldStatus.VERIFIED, verifyValue(Field.MERCHANT, "Fieldwork Supply", rows).status)
        val conflict = verifyValue(Field.TOTAL, "$80.00", rows)
        assertEquals(FieldStatus.CONFLICT, conflict.status)
        assertEquals(Field.SUBTOTAL, conflict.conflictWith)
        val missing = verifyValue(Field.TOTAL, "$99.99", rows)
        assertEquals(FieldStatus.NOT_FOUND, missing.status)
        assertNull(missing.rowIndex)
    }

    @Test
    fun `an order number is not confused with the payment authorization`() {
        val rows = listOf("Order number: FW-82419", "Payment reference: AUTH-717930").map { OcrLine(it, null) }
        assertEquals(FieldStatus.CONFLICT, verifyValue(Field.ORDER_NUMBER, "AUTH-717930", rows).status)
        assertEquals(FieldStatus.VERIFIED, verifyValue(Field.ORDER_NUMBER, "FW-82419", rows).status)
    }

    @Test
    fun `partial amounts and identifiers are not verified`() {
        val rows = listOf("Final total: $86.40", "Order number: FW-82419", "$99.99").map { OcrLine(it, null) }
        assertEquals(FieldStatus.NOT_FOUND, verifyValue(Field.TOTAL, "$8.64", rows).status)
        assertEquals(FieldStatus.NOT_FOUND, verifyValue(Field.ORDER_NUMBER, "FW-8241", rows).status)
        assertEquals(FieldStatus.NOT_FOUND, verifyValue(Field.TOTAL, "$99.99", rows).status)
        assertEquals(FieldStatus.VERIFIED, verifyValue(Field.TOTAL, "$86.40", rows).status)
    }

    @Test
    fun `a second share cannot overwrite the first summary`() {
        val directory = Files.createTempDirectory("need-to-know-exports").toFile()
        try {
            val reimbursement = writeSummaryFile(directory, "Reimbursement · $86.40")
            val warranty = writeSummaryFile(directory, "Warranty · FW-82419")
            assertFalse(reimbursement == warranty)
            assertEquals("Reimbursement · $86.40", reimbursement.readText())
            assertEquals("Warranty · FW-82419", warranty.readText())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `the proof report counts failed cloud attempts without copying receipt values`() {
        val privateReference = "PRIVATE-4412"
        val matches = checkReceiptMatches("Reviewed request mentioning $privateReference", listOf(privateReference, "Not requested", "PRIVATE4412"))
        assertEquals(ReceiptMatches(checked = 2, matched = 1), matches)
        val cloudAttempt = BoundaryEvent(
            at = Instant.EPOCH,
            channel = "Cloud · Firebase AI Logic",
            requestedMode = "ONLY_IN_CLOUD",
            reportedSource = "Unconfirmed",
            network = "Online",
            details = "Approved request text (40 characters). Receipt image bytes: 0.",
            durationMs = 12,
            cloudOutcome = CloudOutcome.FAILED,
            receiptMatches = matches,
        )
        val report = buildProofReport("Online", listOf(cloudAttempt))
        assertTrue(report.contains("Cloud attempts: 1 · confirmed responses: 0"))
        assertTrue(report.contains("Cloud attempt failed"))
        assertTrue(report.contains("Receipt values checked in cloud requests: 2 · matches: 1"))
        assertFalse(report.contains(privateReference))
    }

    @Test
    fun `the shared fixture manifest parses with every field and request`() {
        val manifest = File("../../fixtures/receipts/manifest.json")
        if (!manifest.exists()) return
        val receipts = parseManifest(manifest.readText())
        assertEquals(4, receipts.size)
        assertEquals(8, receipts.sumOf { it.requests.size })
        assertEquals(DemoData.receipt, receipts.first { it.id == "fieldwork" }.reference)
    }

    @Test
    fun `accepts the bare string values Gemini Nano sometimes returns`() {
        val raw = "```json\n{\"merchant\": \"Fieldwork Supply\", \"purchaseDate\": \"Nov 22, 2026\", \"total\": \"\$86.40\", \"address\": \"462 Example Avenue\"}\n```"
        val result = parseSuggestions(raw, DemoData.reimbursement)
        assertEquals(listOf(Field.MERCHANT, Field.PURCHASE_DATE, Field.TOTAL), result.keys.toList())
        assertEquals("\$86.40", result[Field.TOTAL]?.value)
    }
}
