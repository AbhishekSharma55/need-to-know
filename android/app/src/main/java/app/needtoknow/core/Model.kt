package app.needtoknow.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The shared field schema. IDs, labels, and order match `fieldLabels` in web/src/workspace.ts,
 * so prompts, checklists, and exports are identical on Android and Chrome.
 */
@Serializable
enum class Field(val id: String, val label: String) {
    @SerialName("merchant") MERCHANT("merchant", "Merchant"),
    @SerialName("purchaseDate") PURCHASE_DATE("purchaseDate", "Purchase date"),
    @SerialName("total") TOTAL("total", "Final total"),
    @SerialName("product") PRODUCT("product", "Product"),
    @SerialName("orderNumber") ORDER_NUMBER("orderNumber", "Order number"),
    @SerialName("subtotal") SUBTOTAL("subtotal", "Subtotal"),
    @SerialName("name") NAME("name", "Customer name"),
    @SerialName("address") ADDRESS("address", "Address"),
    @SerialName("paymentDigits") PAYMENT_DIGITS("paymentDigits", "Card ending"),
    @SerialName("paymentReference") PAYMENT_REFERENCE("paymentReference", "Payment reference");

    companion object {
        fun fromId(id: String?): Field? = entries.firstOrNull { it.id == id }
    }
}

@Serializable
data class ChecklistItem(val field: Field, val evidence: String, val note: String)

@Serializable
data class Checklist(val title: String, val items: List<ChecklistItem>, val questions: List<String> = emptyList())

/** A checklist available offline: a bundled demo, a manual selection, or a cached cloud result. */
@Serializable
data class SavedChecklist(
    val id: String,
    val checklist: Checklist,
    val source: String,
    val requestText: String = "",
    val savedAt: String = "",
)

/** Approved request context for the cloud call. Android supports pasted request text only. */
data class ChecklistContext(val kind: String, val content: String)

data class Suggestion(val value: String, val source: String)

data class ExportRow(val field: Field, val label: String, val value: String)
