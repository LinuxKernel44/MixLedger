package io.github.linuxkernel44.mixledger.data.client

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** `GET /api/client/me`: who this link is for, and the CSRF token to send with changes. */
@Serializable
data class ClientMeDto(val project: String, val projects: List<String> = emptyList(), val name: String? = null, val csrf: String)

@Serializable
data class NameBody(val name: String)

@Serializable
data class NameDto(val name: String)

/** One row of the client's song list. [state] is the wire status (`in_review`...), [status] its label. */
@Serializable
data class ClientSong(
    val id: Long,
    val name: String,
    val status: String,
    val state: String,
    @SerialName("version_no") val versionNo: Int? = null,
    @SerialName("version_label") val versionLabel: String = "",
    @SerialName("sent_at") val sentAt: String? = null,
    /** The project this song belongs to; shown when one link opens several. */
    val project: String = "",
) {
    /** "Version 3 · Warmer low end", as the web shows it. */
    val versionTag: String get() = versionNo?.let { "Version $it" + if (versionLabel.isNotBlank()) " · $versionLabel" else "" }.orEmpty()
}

@Serializable
data class ClientVersion(
    val id: Long,
    @SerialName("version_no") val versionNo: Int,
    val file: String = "",
    @SerialName("published_at") val publishedAt: String? = null,
    val duration: Double? = null,
    val label: String? = null,
    val note: String? = null,
    val lufs: Double? = null,
) {
    val title: String get() = "Version $versionNo" + if (!label.isNullOrBlank()) " · $label" else ""
}

@Serializable
data class ClientReference(val id: Long, val label: String, val lufs: Double? = null)

@Serializable
data class ClientSongDetail(
    val id: Long,
    val name: String,
    val status: String,
    val state: String,
    val versions: List<ClientVersion> = emptyList(),
    val references: List<ClientReference> = emptyList(),
    @SerialName("latest_version_id") val latestVersionId: Long? = null,
) {
    val latest: ClientVersion? get() = versions.firstOrNull { it.id == latestVersionId } ?: versions.lastOrNull()
}

@Serializable
data class DecisionBody(@SerialName("version_id") val versionId: Long, val note: String = "")

@Serializable
data class DecisionDto(val status: String, val state: String)

@Serializable
data class CommentBody(val at: Double, val body: String)

@Serializable
data class CreatedDto(val id: Long = 0)

// ---- delivery -------------------------------------------------------------------------------------------------------

@Serializable
data class DeliveryItemDto(val id: Long, val kind: String, val title: String, val size: Long? = null) {
    val approvedMix: Boolean get() = kind == "approved"
}

@Serializable
data class DeliveryInfo(
    val project: String,
    val label: String,
    val message: String = "",
    @SerialName("expires_at") val expiresAt: String? = null,
    val items: List<DeliveryItemDto> = emptyList(),
)

/** What the web shows a client for each workflow state (the client never sees "To mix" or "Mixing"). */
fun clientStatusLabel(state: String) = when (state) {
    "in_review" -> "Ready for your review"
    "revision" -> "Changes requested, in progress"
    "approved" -> "Approved"
    else -> "In progress"
}
