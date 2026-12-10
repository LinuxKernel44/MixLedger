package io.github.linuxkernel44.mixledger.data.studio

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/**
 * The server sends some flags as SQLite integers (`0`/`1`) and others as real booleans, depending on the route.
 * This reads both, so a route that switches between them does not break the app.
 */
object LenientBoolean : KSerializer<Boolean> {
    override val descriptor = PrimitiveSerialDescriptor("LenientBoolean", PrimitiveKind.BOOLEAN)
    override fun serialize(encoder: Encoder, value: Boolean) = encoder.encodeBoolean(value)
    override fun deserialize(decoder: Decoder): Boolean {
        val p = (decoder as? JsonDecoder)?.decodeJsonElement() as? JsonPrimitive ?: return decoder.decodeBoolean()
        return p.booleanOrNull ?: ((p.intOrNull ?: 0) != 0)
    }
}

/** The five song states, in the order of the web's status control. */
enum class SongStatus(val wire: String, val label: String) {
    ToMix("to_mix", "To mix"),
    Mixing("mixing", "Mixing"),
    InReview("in_review", "In review"),
    Revision("revision", "Revision"),
    Approved("approved", "Approved");

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: ToMix
    }
}

// ---- dashboard ---------------------------------------------------------------------------------------------------

@Serializable
data class Dashboard(
    @SerialName("unread_notifications") val unreadNotifications: Int = 0,
    val changes: List<ChangeGroup> = emptyList(),
    @SerialName("next_up") val nextUp: List<NextUp> = emptyList(),
    @SerialName("awaiting_client") val awaitingClient: List<Awaiting> = emptyList(),
    val progress: List<Progress> = emptyList(),
)

@Serializable
data class ChangeGroup(
    @SerialName("project_id") val projectId: Long,
    val project: String,
    val total: Int = 0,
    val added: Int = 0,
    val modified: Int = 0,
    val deleted: Int = 0,
    val latest: String? = null,
)

@Serializable
data class NextUp(
    val id: Long,
    val name: String,
    val status: String,
    @SerialName("status_changed_at") val statusChangedAt: String? = null,
    val project: String,
)

@Serializable
data class Awaiting(
    val id: Long,
    val name: String,
    @SerialName("status_changed_at") val statusChangedAt: String? = null,
    val project: String,
)

@Serializable
data class Progress(
    val id: Long,
    val name: String,
    val songs: Int = 0,
    val approved: Int = 0,
    @SerialName("in_review") val inReview: Int = 0,
    val revision: Int = 0,
    val mixing: Int = 0,
    @SerialName("to_mix") val toMix: Int = 0,
) {
    fun count(s: SongStatus) = when (s) {
        SongStatus.Approved -> approved
        SongStatus.InReview -> inReview
        SongStatus.Revision -> revision
        SongStatus.Mixing -> mixing
        SongStatus.ToMix -> toMix
    }
}

// ---- projects ----------------------------------------------------------------------------------------------------

@Serializable
data class ProjectSummary(
    val id: Long,
    val name: String,
    @SerialName("dropbox_path") val dropboxPath: String,
    @SerialName("last_synced_at") val lastSyncedAt: String? = null,
    @SerialName("last_error") val lastError: String? = null,
    @Serializable(with = LenientBoolean::class) val baselined: Boolean = false,
    @SerialName("file_count") val fileCount: Int = 0,
    val unseen: Int = 0,
)

@Serializable
data class ArchivedProject(
    val id: Long,
    val name: String,
    @SerialName("archived_at") val archivedAt: String? = null,
    val hold: Boolean = false,
    @SerialName("purged_at") val purgedAt: String? = null,
    val visitors: Int = 0,
    @SerialName("purge_on") val purgeOn: String? = null,
)

@Serializable
data class ProjectDetail(
    val id: Long,
    val name: String,
    @SerialName("dropbox_path") val dropboxPath: String = "",
    val notes: String = "",
    @SerialName("last_synced_at") val lastSyncedAt: String? = null,
    @SerialName("last_error") val lastError: String? = null,
    val songs: List<SongRow> = emptyList(),
)

@Serializable
data class SongRow(
    val id: Long,
    val name: String,
    val status: String,
    val ignored: Boolean = false,
    @SerialName("audio_files") val audioFiles: Int = 0,
    val files: Int = 0,
    @SerialName("last_modified") val lastModified: String? = null,
    @SerialName("unseen_changes") val unseenChanges: Int = 0,
    @SerialName("checklist_done") val checklistDone: Int = 0,
    @SerialName("checklist_total") val checklistTotal: Int = 0,
)

// ---- songs -------------------------------------------------------------------------------------------------------

@Serializable
data class SongDetail(
    val id: Long,
    val name: String,
    val status: String,
    @SerialName("status_changed_at") val statusChangedAt: String? = null,
    val notes: String = "",
    val ignored: Boolean = false,
    val project: ProjectRef,
    val files: List<SongFile> = emptyList(),
    val checklist: List<ChecklistItem> = emptyList(),
    val events: List<SongEvent> = emptyList(),
)

@Serializable
data class ProjectRef(val id: Long, val name: String)

@Serializable
data class SongFile(val path: String, val size: Long = 0, val modified: String? = null, val group: String = "other")

@Serializable
data class ChecklistItem(val id: Long, val label: String, @Serializable(with = LenientBoolean::class) val done: Boolean = false)

@Serializable
data class SongEvent(
    @SerialName("path_display") val path: String,
    val kind: String,
    val size: Long? = null,
    val at: String,
    @Serializable(with = LenientBoolean::class) val unseen: Boolean = false,
)

@Serializable
data class VersionDto(
    val id: Long,
    @SerialName("version_no") val versionNo: Int,
    val file: String,
    val size: Long? = null,
    val label: String? = null,
    val note: String? = null,
    val source: String? = null,
    val lufs: Double? = null,
    val available: Boolean = true,
    val published: Boolean = false,
    @SerialName("published_at") val publishedAt: String? = null,
    val duration: Double? = null,
    val waveform: String = "pending",
    val comments: List<CommentDto> = emptyList(),
    val approvals: List<ApprovalDto> = emptyList(),
)

@Serializable
data class CommentDto(
    val id: Long,
    val author: String,
    val engineer: Boolean = false,
    @SerialName("parent_id") val parentId: Long? = null,
    val at: Double = 0.0,
    val body: String,
    @SerialName("created_at") val createdAt: String? = null,
    val resolved: Boolean = false,
    /** Client view only: the signed-in visitor wrote this comment (so can delete it). */
    val mine: Boolean = false,
    /** Written on this device while offline and not sent yet. Never comes from the server. */
    val pending: Boolean = false,
    /** Studio view only: this is the engineer's answer to a client's decision (see [ApprovalDto]). */
    @SerialName("approval_id") val approvalId: Long? = null,
)

@Serializable
data class ApprovalDto(
    val kind: String,
    val note: String = "",
    val at: String? = null,
    @SerialName("display_name") val displayName: String = "",
    val id: Long = 0,
)

// ---- notifications, journal, search ------------------------------------------------------------------------------

@Serializable
data class NotificationsDto(val unread: Int = 0, val items: List<NotificationDto> = emptyList())

@Serializable
data class NotificationDto(
    val id: Long,
    val kind: String,
    val title: String,
    val body: String = "",
    @SerialName("project_id") val projectId: Long? = null,
    @SerialName("song_id") val songId: Long? = null,
    val count: Int = 1,
    @SerialName("created_at") val createdAt: String? = null,
    @Serializable(with = LenientBoolean::class) val unread: Boolean = false,
)

@Serializable
data class JournalEvent(
    val kind: String,
    val at: String? = null,
    val who: String = "",
    val text: String = "",
    val detail: String? = null,
    val tone: String? = null,
    val project: String? = null,
    @SerialName("project_id") val projectId: Long? = null,
    val song: String? = null,
    @SerialName("song_id") val songId: Long? = null,
)

@Serializable
data class SearchHit(val type: String, val title: String, val sub: String = "", val href: String = "") {
    /** `#/project/3` and `#/song/7` are the web's routes; the app maps them to its own screens. */
    val target: Target? get() {
        val m = Regex("^#/(project|song)/(\\d+)$").find(href) ?: return null
        val id = m.groupValues[2].toLong()
        return if (m.groupValues[1] == "project") Target.Project(id) else Target.Song(id)
    }

    sealed interface Target {
        data class Project(val id: Long) : Target
        data class Song(val id: Long) : Target
    }
}

// ---- links, visitors, deliveries ---------------------------------------------------------------------------------

@Serializable
data class LinkDto(
    val id: Long,
    val label: String,
    val url: String,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("expires_at") val expiresAt: String? = null,
    val revoked: Boolean = false,
    val expired: Boolean = false,
    @SerialName("last_used_at") val lastUsedAt: String? = null,
    val visitors: Int = 0,
    @SerialName("project_id") val projectId: Long = 0,
    /** What the link opens, as one line: a project name, "A and B", or "All projects". */
    val project: String = "",
    @SerialName("project_archived") val projectArchived: Boolean = false,
    @SerialName("all_projects") val allProjects: Boolean = false,
    val projects: List<LinkProject> = emptyList(),
) {
    val active get() = !revoked && !expired

    /** True when the link opens more than one project (or all of them), so rows must say which. */
    val severalProjects get() = allProjects || projects.size > 1
}

@Serializable
data class LinkProject(val id: Long, val name: String, val archived: Boolean = false)

@Serializable
data class VisitorDto(
    val id: Long,
    @SerialName("display_name") val displayName: String,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("last_seen_at") val lastSeenAt: String? = null,
    val link: String = "",
    val comments: Int = 0,
)

@Serializable
data class DeliveryDto(
    val id: Long,
    val label: String,
    val message: String = "",
    val status: String,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("expires_at") val expiresAt: String? = null,
    @SerialName("first_opened_at") val firstOpenedAt: String? = null,
    @SerialName("last_opened_at") val lastOpenedAt: String? = null,
    val downloads: Int = 0,
    val items: List<DeliveryItem> = emptyList(),
    val url: String? = null,
)

@Serializable
data class DeliveryItem(val title: String, val size: Long? = null)

@Serializable
data class Deliverables(val approved: List<ApprovedMix> = emptyList(), val files: List<ProjectFile> = emptyList())

@Serializable
data class ApprovedMix(
    @SerialName("version_id") val versionId: Long,
    @SerialName("song_id") val songId: Long,
    val song: String,
    @SerialName("version_no") val versionNo: Int,
    val label: String? = null,
    val file: String,
    val size: Long? = null,
)

@Serializable
data class ProjectFile(val id: Long, val path: String, val size: Long = 0)

// ---- Dropbox -----------------------------------------------------------------------------------------------------

@Serializable
data class DropboxStatus(
    val configured: Boolean = false,
    val connected: Boolean = false,
    val account: String? = null,
    @SerialName("needs_reauth") val needsReauth: Boolean = false,
)

@Serializable
data class DropboxFolders(val folders: List<DropboxFolder> = emptyList())

@Serializable
data class DropboxFolder(val name: String, val path: String)

// ---- small request / response bodies -----------------------------------------------------------------------------

@Serializable data class IdResponse(val id: Long = 0, val url: String? = null, val name: String? = null)
@Serializable data class Created(val id: Long = 0, val url: String? = null)
@Serializable data class AckResponse(val ok: Boolean = true, val queued: Boolean = false)
@Serializable data class NewProject(@SerialName("dropbox_path") val dropboxPath: String, val name: String? = null)
@Serializable data class ArchiveBody(val archived: Boolean)
@Serializable data class HoldBody(val hold: Boolean)
@Serializable data class ProjectPatch(val name: String? = null, val notes: String? = null)
@Serializable data class NewSong(val name: String)
@Serializable data class SongPatch(val name: String? = null, val status: String? = null, val notes: String? = null, val ignored: Boolean? = null)
@Serializable data class NewItem(val label: String)
@Serializable data class ItemPatch(val done: Boolean? = null, val label: String? = null)
@Serializable data class NewLink(val label: String, @SerialName("expires_days") val expiresDays: Int? = null)
@Serializable data class UpdateLink(
    val label: String? = null,
    @SerialName("expires_days") val expiresDays: Int? = null,
    @SerialName("never_expires") val neverExpires: Boolean = false,
    @SerialName("project_ids") val projectIds: List<Long>? = null,
    @SerialName("all_projects") val allProjects: Boolean? = null,
)
@Serializable data class NewScopedLink(
    val label: String,
    @SerialName("expires_days") val expiresDays: Int? = null,
    @SerialName("project_ids") val projectIds: List<Long> = emptyList(),
    @SerialName("all_projects") val allProjects: Boolean = false,
)
@Serializable data class PublishBody(val published: Boolean)
@Serializable data class ResolveBody(val resolved: Boolean)
@Serializable
data class Reply(
    @SerialName("version_id") val versionId: Long,
    @SerialName("parent_id") val parentId: Long? = null,
    val at: Double = 0.0,
    val body: String,
    @SerialName("approval_id") val approvalId: Long? = null,
)

@Serializable data class NewDeliveryItem(@SerialName("version_id") val versionId: Long? = null, @SerialName("file_id") val fileId: Long? = null)
@Serializable
data class NewDelivery(
    val label: String,
    val message: String = "",
    @SerialName("expires_days") val expiresDays: Int? = null,
    val items: List<NewDeliveryItem>,
)

// ---- player ------------------------------------------------------------------------------------------------------

@Serializable
data class StreamDto(val url: String, val lufs: Double? = null)

@Serializable
data class PeaksDto(val ready: Boolean = false, val duration: Double? = null, val peaks: List<Float> = emptyList())

@Serializable
data class CompareDto(val versions: List<CompareVersion> = emptyList(), val references: List<CompareRef> = emptyList())

@Serializable
data class CompareVersion(
    val id: Long,
    @SerialName("version_no") val versionNo: Int,
    val label: String? = null,
    val file: String = "",
    val duration: Double? = null,
)

@Serializable
data class CompareRef(val id: Long, val label: String)

/** A reference track attached to a song (studio view). */
@Serializable
data class ReferenceDto(
    val id: Long,
    val label: String,
    val file: String = "",
    val size: Long? = null,
    @Serializable(with = LenientBoolean::class) val published: Boolean = false,
    val duration: Double? = null,
    @Serializable(with = LenientBoolean::class) val analyzed: Boolean = false,
)

@Serializable
data class DropboxEntry(val kind: String, val name: String = "", val path: String = "", val size: Long? = null) {
    val isFolder get() = kind == "folder"
}

@Serializable
data class DropboxBrowse(val path: String = "", val entries: List<DropboxEntry> = emptyList())

@Serializable data class AttachVersionBody(@SerialName("dropbox_path") val dropboxPath: String, val label: String = "")
@Serializable data class AttachReferenceBody(@SerialName("dropbox_path") val dropboxPath: String, val label: String)
@Serializable data class PublishRefBody(val published: Boolean)
@Serializable data class PatchVersionBody(val label: String? = null, val note: String? = null)

@Serializable data class PrivacyDto(val contact: String = "")
@Serializable data class ChecklistTemplateDto(val items: List<String> = emptyList())
