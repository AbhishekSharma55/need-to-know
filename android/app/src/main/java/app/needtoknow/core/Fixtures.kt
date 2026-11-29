package app.needtoknow.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

/** fixtures/receipts/manifest.json, shared with the Chrome benchmark. */
@Serializable
data class FixtureRequest(val preset: String, val text: String, val fields: List<Field>)

@Serializable
data class FixtureReceipt(
    val id: String,
    val image: String,
    val layout: String = "",
    val fields: Map<String, String>,
    val requests: List<FixtureRequest>,
) {
    val reference: Map<Field, String>
        get() = fields.mapNotNull { (id, value) -> Field.fromId(id)?.let { it to value } }.toMap()
}

private val fixtureJson = Json { ignoreUnknownKeys = true }

fun parseManifest(text: String): List<FixtureReceipt> = fixtureJson.decodeFromString(text)
