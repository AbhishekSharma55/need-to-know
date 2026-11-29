package app.needtoknow.core

/** Mirrors demoReceipt, demoChecklists, and demoRequests in web/src/workspace.ts. */
object DemoData {
    val receipt: Map<Field, String> = mapOf(
        Field.MERCHANT to "Fieldwork Supply",
        Field.PURCHASE_DATE to "Nov 22, 2026",
        Field.TOTAL to "$86.40",
        Field.PRODUCT to "Studio Wireless Headphones",
        Field.ORDER_NUMBER to "FW-82419",
        Field.SUBTOTAL to "$80.00",
        Field.NAME to "Jamie Morgan",
        Field.ADDRESS to "462 Example Avenue",
        Field.PAYMENT_DIGITS to "4826",
        Field.PAYMENT_REFERENCE to "AUTH-717930",
    )

    val reimbursement = Checklist(
        title = "Work reimbursement",
        items = listOf(
            ChecklistItem(Field.MERCHANT, "Include the retailer", "Identifies where you made the purchase."),
            ChecklistItem(Field.PURCHASE_DATE, "transaction date", "Shows when the expense was incurred."),
            ChecklistItem(Field.TOTAL, "use the final amount", "Uses the amount paid, including tax."),
        ),
    )

    val warranty = Checklist(
        title = "Warranty request",
        items = listOf(
            ChecklistItem(Field.PRODUCT, "Provide what you bought", "Identifies the item the claim is for."),
            ChecklistItem(Field.PURCHASE_DATE, "purchase date", "Shows when you bought the item."),
            ChecklistItem(Field.ORDER_NUMBER, "the original order reference", "Identifies the order instead of the payment authorization."),
        ),
    )

    const val REIMBURSEMENT_REQUEST =
        "Include the retailer, transaction date, and amount you paid. If the receipt lists both a subtotal and a final amount, use the final amount."
    const val WARRANTY_REQUEST =
        "Provide what you bought, the purchase date, and the original order reference. A payment authorization code is a different reference."

    val bundled: List<SavedChecklist> = listOf(
        SavedChecklist("demo-reimbursement", reimbursement, "Sample checklist", REIMBURSEMENT_REQUEST),
        SavedChecklist("demo-warranty", warranty, "Sample checklist", WARRANTY_REQUEST),
    )
}
