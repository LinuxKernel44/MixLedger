package io.github.linuxkernel44.mixledger.data.studio

import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Offline sample studio for the demo mode: a few projects, songs, versions, comments and links held in memory, so every
 * screen can be explored with no server. Changes last until the app closes.
 */
class DemoStudioRepository(private val clock: () -> Instant = Instant::now) : StudioRepository {
    override val isDemo = true

    /** Where the synthetic audio is written; the app points this at its cache directory. */
    var audioDir: java.io.File = java.io.File(System.getProperty("java.io.tmpdir") ?: ".", "mixledger-demo-audio")
    override val playback by lazy { io.github.linuxkernel44.mixledger.data.player.DemoPlaybackBackend(this) }

    private val ids = AtomicLong(1000)
    private fun ago(minutes: Long): String = clock().minus(minutes, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS).toString()
    private fun ahead(days: Long): String = clock().plus(days, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString()

    private class P(val id: Long, var name: String, val path: String, var notes: String, var archivedAt: String? = null, var hold: Boolean = false, var syncedMin: Long = 12)
    private class S(
        val id: Long, val projectId: Long, var name: String, var status: SongStatus, var changedMin: Long, var notes: String = "",
        var ignored: Boolean = false, val manual: Boolean = false,
    ) {
        val checklist = mutableListOf<ChecklistItem>()
    }
    private class V(val id: Long, val songId: Long, val no: Int, val file: String, val label: String?, var published: Boolean, val duration: Double, val lufs: Double?) {
        val comments = mutableListOf<CommentDto>()
        val approvals = mutableListOf<ApprovalDto>()
    }

    private val projects = mutableListOf(
        P(1, "Nora - Night Drive EP", "/Clients/Nora/Night Drive EP", "Prefers warm low end. Reference: the first Tycho record. Invoice after final delivery."),
        P(2, "The Wolves - Debut Album", "/Clients/The Wolves/Debut", "Live-room recordings, drums are close-miked. Mastering by the label."),
        P(3, "Maple St. Sessions", "/Clients/Maple St", "", archivedAt = ago(60L * 24 * 40)),
    )
    private val songs = mutableListOf(
        S(11, 1, "Night Drive", SongStatus.InReview, 60 * 20),
        S(12, 1, "Glass Houses", SongStatus.Revision, 60 * 30),
        S(13, 1, "Slow Burn", SongStatus.Approved, 60 * 24 * 6),
        S(14, 1, "Afterglow", SongStatus.Mixing, 60 * 50),
        S(15, 1, "Interlude", SongStatus.ToMix, 60 * 24 * 3),
        S(21, 2, "Hollow Crown", SongStatus.Mixing, 60 * 9),
        S(22, 2, "Wolf Hour", SongStatus.ToMix, 60 * 24 * 2),
        S(23, 2, "Salt and Iron", SongStatus.InReview, 60 * 40),
    )
    private val versions = mutableListOf<V>()
    private class R(val id: Long, val songId: Long, val label: String, val file: String, var published: Boolean, val duration: Double, val lufs: Double)
    private val refs = mutableListOf(
        R(201, 11, "Late-night synthwave reference", "Reference - Late Night.wav", true, 196.0, -8.4),
        R(202, 12, "Warm acoustic reference", "Reference - Warm Room.wav", false, 175.0, -11.2),
    )
    private fun scoped(link: LinkDto, ids: List<Long>, all: Boolean): LinkDto {
        val chosen = ids.mapNotNull { id -> projects.firstOrNull { it.id == id } }
        val names = chosen.map { it.name }
        val line = when {
            all -> "All projects"
            names.size <= 1 -> names.firstOrNull().orEmpty()
            names.size == 2 -> "${names[0]} and ${names[1]}"
            else -> "${names[0]} and ${names.size - 1} more"
        }
        return link.copy(
            allProjects = all, projectId = ids.firstOrNull() ?: 0, project = line,
            projects = chosen.map { LinkProject(it.id, it.name, it.archivedAt != null) },
        )
    }

    private val links = mutableListOf(
        scoped(LinkDto(31, "Nora", "https://demo.mixledger.example/p/demo-link-nora", ago(60 * 24 * 14), ahead(16), lastUsedAt = ago(60 * 5), visitors = 1), listOf(1), false),
        scoped(LinkDto(32, "Nora's manager", "https://demo.mixledger.example/p/demo-link-manager", ago(60 * 24 * 10), null, lastUsedAt = ago(60 * 24 * 2), visitors = 1), listOf(1), false),
        scoped(LinkDto(33, "Label A&R", "https://demo.mixledger.example/p/demo-link-label", ago(60 * 24 * 3), ahead(27)), listOf(2), false),
        scoped(LinkDto(34, "Sam (every project)", "https://demo.mixledger.example/p/demo-link-sam", ago(60 * 24), null, lastUsedAt = ago(60 * 3), visitors = 1), listOf(1), true),
    )
    private val visitors = mutableListOf(
        VisitorDto(41, "Nora", ago(60 * 24 * 14), ago(60 * 5), "Nora", 3),
        VisitorDto(42, "Sam (manager)", ago(60 * 24 * 9), ago(60 * 24 * 2), "Nora's manager", 1),
    )
    private val deliveries = mutableListOf(
        DeliveryDto(51, "Nora", "Here are the approved mixes. Thank you!", "opened", ago(60 * 24 * 3), ahead(27), ago(60 * 24 * 2), ago(60 * 20), 2,
            listOf(DeliveryItem("Slow Burn (approved mix)", 41_800_000), DeliveryItem("Night Drive - stems.zip", 612_000_000)), "https://demo.mixledger.example/d/demo-delivery-nora"),
    )
    private val notifications = mutableListOf(
        NotificationDto(61, "decision", "Nora requested changes", "Glass Houses v2", 1, 12, 1, ago(60 * 3), true),
        NotificationDto(62, "comment", "New comment from Nora", "Night Drive v3 at 1:12", 1, 11, 1, ago(60 * 5), true),
        NotificationDto(63, "files", "3 files changed", "Nora - Night Drive EP", 1, null, 3, ago(60 * 22), false),
    )
    private var unseenChanges = mutableListOf(ChangeGroup(2, "The Wolves - Debut Album", 4, 3, 1, 0, ago(60 * 9)))
    private val checklistTemplate = listOf("Balance", "Vocals", "Low end", "Stereo image", "Loudness", "Final listen")

    init {
        for (s in songs) {
            checklistTemplate.forEachIndexed { i, label ->
                s.checklist += ChecklistItem(ids.incrementAndGet(), label, done = s.status == SongStatus.Approved || (s.status == SongStatus.InReview && i < 4) || (s.status == SongStatus.Revision && i < 2))
            }
        }
        val nd = V(101, 11, 3, "Night Drive - v3.wav", "Warmer low end", true, 214.0, -9.8)
        nd.comments += CommentDto(1, "Nora", false, null, 72.0, "The bass feels huge here. Love it.", ago(60 * 5))
        nd.comments += CommentDto(2, "Engineer", true, 1, 72.0, "Great, I will keep that level.", ago(60 * 4))
        nd.comments += CommentDto(3, "Nora", false, null, 148.5, "Could the last chorus vocal sit a bit lower?", ago(60 * 5), false)
        versions += V(100, 11, 2, "Night Drive - v2.wav", "First client mix", false, 214.0, -10.4)
        versions += nd
        val gh = V(110, 12, 2, "Glass Houses - v2.wav", null, true, 187.0, -9.1)
        gh.comments += CommentDto(4, "Nora", false, null, 31.0, "The intro guitar is too bright for me.", ago(60 * 3))
        gh.approvals += ApprovalDto("changes_requested", "Brighter than I expected, otherwise great.", ago(60 * 3), "Nora", id = 51)
        versions += gh
        val sb = V(120, 13, 1, "Slow Burn - v1.wav", "Approved", true, 241.0, -9.5)
        sb.approvals += ApprovalDto("approved", "Perfect.", ago(60 * 24 * 6), "Nora", id = 52)
        versions += sb
        val si = V(130, 23, 1, "Salt and Iron - v1.wav", "First pass", true, 203.0, -10.9)
        versions += si
    }

    private fun ghost(): Nothing = throw IllegalStateException("Not found")
    private fun proj(id: Long) = projects.firstOrNull { it.id == id } ?: ghost()
    private fun sng(id: Long) = songs.firstOrNull { it.id == id } ?: ghost()

    override suspend fun dashboard(): Dashboard {
        val live = projects.filter { it.archivedAt == null }
        val liveSongs = songs.filter { !it.ignored && proj(it.projectId).archivedAt == null }
        fun order(s: S) = when (s.status) { SongStatus.Revision -> 0; SongStatus.Mixing -> 1; else -> 2 }
        return Dashboard(
            unreadNotifications = notifications.count { it.unread },
            changes = unseenChanges.toList(),
            nextUp = liveSongs.filter { it.status in setOf(SongStatus.Revision, SongStatus.Mixing, SongStatus.ToMix) }
                .sortedWith(compareBy({ order(it) }, { -it.changedMin })).take(8)
                .map { NextUp(it.id, it.name, it.status.wire, ago(it.changedMin), proj(it.projectId).name) },
            awaitingClient = liveSongs.filter { it.status == SongStatus.InReview }
                .map { Awaiting(it.id, it.name, ago(it.changedMin), proj(it.projectId).name) },
            progress = live.map { p ->
                val ss = liveSongs.filter { it.projectId == p.id }
                fun n(st: SongStatus) = ss.count { it.status == st }
                Progress(p.id, p.name, ss.size, n(SongStatus.Approved), n(SongStatus.InReview), n(SongStatus.Revision), n(SongStatus.Mixing), n(SongStatus.ToMix))
            },
        )
    }

    override suspend fun markChangesSeen() { unseenChanges.clear() }

    override suspend fun dropboxStatus() = DropboxStatus(configured = true, connected = true, account = "Demo studio")
    override suspend fun dropboxConnectUrl(): String = "https://www.dropbox.com/"
    override suspend fun dropboxFolders(path: String): List<DropboxFolder> = when (path) {
        "" -> listOf(DropboxFolder("Clients", "/Clients"), DropboxFolder("Archive", "/Archive"))
        "/Clients" -> listOf(DropboxFolder("Nora", "/Clients/Nora"), DropboxFolder("The Wolves", "/Clients/The Wolves"), DropboxFolder("Harbor Lights", "/Clients/Harbor Lights"))
        else -> emptyList()
    }

    override suspend fun projects() = projects.filter { it.archivedAt == null }.sortedBy { it.name.lowercase() }.map { p ->
        ProjectSummary(p.id, p.name, p.path, ago(p.syncedMin), null, true, songs.filter { it.projectId == p.id }.size * 7 + 3,
            if (p.id == 2L) 4 else 0)
    }

    override suspend fun archivedProjects() = projects.filter { it.archivedAt != null }.map {
        ArchivedProject(it.id, it.name, it.archivedAt, it.hold, null, 1, if (it.hold) null else ahead(325).substringBefore('T'))
    }

    override suspend fun addProject(dropboxPath: String, name: String?) {
        val n = name?.takeIf { it.isNotBlank() } ?: dropboxPath.trimEnd('/').substringAfterLast('/')
        projects += P(ids.incrementAndGet(), n, dropboxPath, "", syncedMin = 0)
    }
    override suspend fun syncProject(id: Long) { proj(id).syncedMin = 0 }
    override suspend fun archiveProject(id: Long, archived: Boolean) { proj(id).archivedAt = if (archived) ago(0) else null }
    override suspend fun holdProject(id: Long, hold: Boolean) { proj(id).hold = hold }
    override suspend fun removeProject(id: Long) { projects.removeAll { it.id == id }; songs.removeAll { it.projectId == id } }

    override suspend fun project(id: Long): ProjectDetail {
        val p = proj(id)
        return ProjectDetail(p.id, p.name, p.path, p.notes, ago(p.syncedMin), null, songs.filter { it.projectId == id }.sortedBy { it.name.lowercase() }.map { s ->
            SongRow(s.id, s.name, s.status.wire, s.ignored, if (s.manual) 0 else 3, if (s.manual) 0 else 6, ago(s.changedMin), 0, s.checklist.count { it.done }, s.checklist.size)
        })
    }
    override suspend fun renameProject(id: Long, name: String) { proj(id).name = name.trim() }
    override suspend fun saveProjectNotes(id: Long, notes: String) { proj(id).notes = notes }
    override suspend fun addSong(projectId: Long, name: String) {
        val s = S(ids.incrementAndGet(), projectId, name.trim(), SongStatus.ToMix, 0, manual = true)
        checklistTemplate.forEach { s.checklist += ChecklistItem(ids.incrementAndGet(), it) }
        songs += s
    }

    override suspend fun song(id: Long): SongDetail {
        val s = sng(id)
        val p = proj(s.projectId)
        val files = if (s.manual) emptyList() else listOf(
            SongFile("Mix/${s.name} - v1.wav", 41_800_000, ago(60 * 24 * 4), "audio"),
            SongFile("Mix/${s.name} - v2.wav", 42_300_000, ago(60 * 30), "audio"),
            SongFile("Session/${s.name}.ptx", 18_400_000, ago(60 * 26), "session"),
            SongFile("Notes.txt", 1_200, ago(60 * 24 * 5), "other"),
        )
        val events = if (s.manual) emptyList() else listOf(SongEvent("/${p.name}/${s.name}/Mix/${s.name} - v2.wav", "added", 42_300_000, ago(60 * 30), s.status == SongStatus.Mixing))
        return SongDetail(s.id, s.name, s.status.wire, ago(s.changedMin), s.notes, s.ignored, ProjectRef(p.id, p.name), files, s.checklist.toList(), events)
    }
    override suspend fun setSongStatus(id: Long, status: SongStatus) { sng(id).apply { this.status = status; changedMin = 0 } }
    override suspend fun saveSongNotes(id: Long, notes: String) { sng(id).notes = notes }
    override suspend fun setSongIgnored(id: Long, ignored: Boolean) { sng(id).ignored = ignored }
    override suspend fun deleteSong(id: Long) { songs.removeAll { it.id == id && it.manual } }
    override suspend fun addChecklistItem(songId: Long, label: String) { sng(songId).checklist += ChecklistItem(ids.incrementAndGet(), label.trim()) }
    override suspend fun setChecklistDone(itemId: Long, done: Boolean) {
        songs.forEach { s -> val i = s.checklist.indexOfFirst { it.id == itemId }; if (i >= 0) s.checklist[i] = s.checklist[i].copy(done = done) }
    }
    override suspend fun deleteChecklistItem(itemId: Long) { songs.forEach { s -> s.checklist.removeAll { it.id == itemId } } }

    override suspend fun versions(songId: Long) = versions.filter { it.songId == songId }.sortedBy { it.no }.map { v ->
        VersionDto(v.id, v.no, v.file, 42_000_000, v.label, null, "folder", v.lufs, true, v.published, if (v.published) ago(60 * 20) else null, v.duration, "ready",
            v.comments.sortedBy { it.at }, v.approvals.toList())
    }
    override suspend fun publishVersion(versionId: Long, published: Boolean) {
        val v = versions.first { it.id == versionId }
        v.published = published
        if (published) sng(v.songId).apply { status = SongStatus.InReview; changedMin = 0 }
    }
    override suspend fun reply(versionId: Long, parentId: Long?, at: Double, body: String) {
        val v = versions.first { it.id == versionId }
        val atSeconds = parentId?.let { pid -> v.comments.firstOrNull { it.id == pid }?.at } ?: at
        v.comments += CommentDto(ids.incrementAndGet(), "Engineer", true, parentId, atSeconds, body.trim(), ago(0))
    }
    override suspend fun answerDecision(versionId: Long, approvalId: Long, body: String) {
        val v = versions.first { it.id == versionId }
        require(v.approvals.any { it.id == approvalId }) { "Decision not found." }
        v.comments += CommentDto(ids.incrementAndGet(), "Engineer", true, null, 0.0, body.trim(), ago(0), approvalId = approvalId)
    }
    override suspend fun resolveComment(commentId: Long, resolved: Boolean) {
        versions.forEach { v -> val i = v.comments.indexOfFirst { it.id == commentId }; if (i >= 0) v.comments[i] = v.comments[i].copy(resolved = resolved) }
    }
    override suspend fun deleteComment(commentId: Long) { versions.forEach { v -> v.comments.removeAll { it.id == commentId } } }

    override suspend fun deleteVersion(versionId: Long) { versions.removeAll { it.id == versionId } }
    override suspend fun attachVersion(songId: Long, dropboxPath: String, label: String) {
        val no = (versions.filter { it.songId == songId }.maxOfOrNull { it.no } ?: 0) + 1
        versions += V(ids.incrementAndGet(), songId, no, dropboxPath.substringAfterLast('/'), label.trim().ifEmpty { null }, false, 168.0, -10.0)
    }
    override suspend fun references(songId: Long) = refs.filter { it.songId == songId }.map { ReferenceDto(it.id, it.label, it.file, 31_000_000, it.published, it.duration, true) }
    override suspend fun addReference(songId: Long, dropboxPath: String, label: String) {
        refs += R(ids.incrementAndGet(), songId, label.trim(), dropboxPath.substringAfterLast('/'), false, 180.0, -9.0)
    }
    override suspend fun publishReference(id: Long, published: Boolean) { refs.first { it.id == id }.published = published }
    override suspend fun deleteReference(id: Long) { refs.removeAll { it.id == id } }
    override suspend fun dropboxBrowse(path: String): DropboxBrowse = when (path) {
        "", "/" -> DropboxBrowse("", listOf(DropboxEntry("folder", "Clients", "/Clients"), DropboxEntry("folder", "References", "/References")))
        "/References" -> DropboxBrowse(path, listOf(
            DropboxEntry("file", "Mood board - Dusk.wav", "/References/Mood board - Dusk.wav", 30_000_000),
            DropboxEntry("file", "Mood board - Neon.mp3", "/References/Mood board - Neon.mp3", 9_000_000),
        ))
        else -> DropboxBrowse(path, listOf(
            DropboxEntry("file", "Mix print - v4.wav", "$path/Mix print - v4.wav", 42_000_000),
            DropboxEntry("file", "Alt mix - bright.wav", "$path/Alt mix - bright.wav", 42_000_000),
        ))
    }

    /** Hooks for the demo audio backend. */
    internal fun demoVersions(songId: Long) = versions.filter { it.songId == songId }.sortedBy { it.no }
        .map { DemoVersion(it.id, it.no, it.label, it.file, it.duration, it.lufs ?: -10.0) }
    internal fun demoReferences(songId: Long) = refs.filter { it.songId == songId }.map { DemoReference(it.id, it.label, it.file, it.duration, it.lufs) }
    internal fun demoVersionById(id: Long) = versions.first { it.id == id }.let { DemoVersion(it.id, it.no, it.label, it.file, it.duration, it.lufs ?: -10.0) }
    internal fun demoReferenceById(id: Long) = refs.first { it.id == id }.let { DemoReference(it.id, it.label, it.file, it.duration, it.lufs) }
    /** What the demo client sees: songs of the first project that have a published version, with only those versions. */
    internal fun demoClientSongs(): List<DemoClientSong> = songs.filter { it.projectId == 1L && !it.ignored }.mapNotNull { s ->
        val vs = versions.filter { it.songId == s.id && it.published }.sortedBy { it.no }
        if (vs.isEmpty()) null else DemoClientSong(s.id, s.name, s.status, vs.map { DemoVersion(it.id, it.no, it.label, it.file, it.duration, it.lufs ?: -10.0) }, ago(60 * 20))
    }.sortedBy { it.name.lowercase() }
    internal fun demoClientProject() = proj(1).name
    internal fun demoPublishedReferences(songId: Long) = refs.filter { it.songId == songId && it.published }.map { DemoReference(it.id, it.label, it.file, it.duration, it.lufs) }

    /** A client's comment (the engineer's replies come from [reply]). */
    internal fun demoClientComment(versionId: Long, at: Double, body: String, author: String): Long {
        val v = versions.first { it.id == versionId }
        val id = ids.incrementAndGet()
        v.comments += CommentDto(id, author, false, null, at, body.trim(), ago(0))
        return id
    }

    internal fun demoDecide(songId: Long, versionId: Long, kind: String, note: String, author: String) {
        val v = versions.first { it.id == versionId }
        v.approvals += ApprovalDto(kind, note.trim(), ago(0), author, id = ids.incrementAndGet())
        sng(songId).apply { status = if (kind == "approved") SongStatus.Approved else SongStatus.Revision; changedMin = 0 }
    }

    internal fun demoComments(versionId: Long) = versions.first { it.id == versionId }.comments.sortedBy { it.at }

    override suspend fun links(projectId: Long) = links.filter { l -> l.allProjects || l.projects.any { it.id == projectId } }
    override suspend fun allLinks() = links.toList()
    override suspend fun createLink(projectId: Long, label: String, expiresDays: Int?): String = createLinkFor(label, expiresDays, listOf(projectId), false)
    override suspend fun createLinkFor(label: String, expiresDays: Int?, projectIds: List<Long>, allProjects: Boolean): String {
        require(allProjects || projectIds.isNotEmpty()) { "Pick at least one project." }
        val id = ids.incrementAndGet()
        val url = "https://demo.mixledger.example/p/demo-link-$id"
        val scope = if (allProjects) listOf(projects.first().id) else projectIds.distinct()
        links.add(0, scoped(LinkDto(id, label.trim(), url, ago(0), expiresDays?.let { ahead(it.toLong()) }), scope, allProjects))
        return url
    }
    override suspend fun revokeLink(id: Long) { links.replaceAll { if (it.id == id) it.copy(revoked = true) else it } }
    override suspend fun restoreLink(id: Long) {
        val link = links.firstOrNull { it.id == id } ?: return
        require(!link.expired) { "This link has expired. Give it a new expiry first." }
        links.replaceAll { if (it.id == id) it.copy(revoked = false) else it }
    }
    override suspend fun updateLink(id: Long, label: String?, expiresDays: Int?, neverExpires: Boolean, projectIds: List<Long>?, allProjects: Boolean?): LinkDto {
        require(!(neverExpires && expiresDays != null)) { "Choose an expiry or never, not both." }
        require(label == null || label.isNotBlank()) { "The name cannot be empty." }
        require(!(allProjects == true && !projectIds.isNullOrEmpty())) { "Choose projects or all projects, not both." }
        require(projectIds == null || projectIds.isNotEmpty()) { "Pick at least one project." }
        var updated: LinkDto? = null
        links.replaceAll {
            if (it.id != id) it else {
                val renamed = it.copy(
                    label = label?.trim() ?: it.label,
                    expiresAt = when { neverExpires -> null; expiresDays != null -> ahead(expiresDays.toLong()); else -> it.expiresAt },
                    expired = if (neverExpires || expiresDays != null) false else it.expired,
                )
                val everything = allProjects ?: (projectIds == null && it.allProjects)
                val scope = projectIds?.distinct() ?: it.projects.map { p -> p.id }
                scoped(renamed, scope, everything).also { l -> updated = l }
            }
        }
        return checkNotNull(updated) { "Link not found." }
    }
    override suspend fun deleteLink(id: Long) { links.removeAll { it.id == id } }
    override suspend fun visitors(projectId: Long) = if (projectId == 1L) visitors.toList() else emptyList()
    override suspend fun deleteVisitor(id: Long) { visitors.removeAll { it.id == id } }

    private var privacy = "privacy@mixledger.example.com"
    private var checklist = listOf("Mix approved", "Mastered", "Metadata filled in", "Artwork received")
    override suspend fun privacyContact() = privacy
    override suspend fun setPrivacyContact(contact: String) = contact.trim().also { privacy = it }
    override suspend fun checklistTemplate() = checklist
    override suspend fun setChecklistTemplate(items: List<String>) = items.map { it.trim().take(120) }.filter { it.isNotEmpty() }.also { checklist = it }
    override suspend fun exportVisitor(id: Long): String {
        val v = visitors.firstOrNull { it.id == id } ?: throw io.github.linuxkernel44.mixledger.data.net.ApiException(io.github.linuxkernel44.mixledger.data.net.ApiErrorKind.NotFound, 404, "Visitor not found.")
        return "{\n  \"visitor\": {\n    \"display_name\": \"${v.displayName}\",\n    \"comments\": ${v.comments}\n  }\n}"
    }

    override suspend fun deliveries(projectId: Long) = if (projectId == 1L) deliveries.toList() else emptyList()
    override suspend fun deliverables(projectId: Long): Deliverables = if (projectId != 1L) Deliverables() else Deliverables(
        approved = listOf(ApprovedMix(120, 13, "Slow Burn", 1, "Approved", "Slow Burn - v1.wav", 41_800_000)),
        files = listOf(ProjectFile(1, "/Clients/Nora/Night Drive EP/Night Drive/Stems/Night Drive - stems.zip", 612_000_000), ProjectFile(2, "/Clients/Nora/Night Drive EP/Artwork/cover.png", 3_400_000)),
    )
    override suspend fun createDelivery(projectId: Long, body: NewDelivery): String {
        val id = ids.incrementAndGet()
        val url = "https://demo.mixledger.example/d/demo-delivery-$id"
        deliveries.add(0, DeliveryDto(id, body.label.trim(), body.message, "waiting", ago(0), body.expiresDays?.let { ahead(it.toLong()) }, null, null, 0,
            body.items.map { DeliveryItem(if (it.versionId != null) "Approved mix" else "Project file", null) }, url))
        return url
    }
    override suspend fun revokeDelivery(id: Long) { deliveries.replaceAll { if (it.id == id) it.copy(status = "revoked", url = null) else it } }
    override suspend fun deleteDelivery(id: Long) { deliveries.removeAll { it.id == id } }

    override suspend fun notifications() = NotificationsDto(notifications.count { it.unread }, notifications.toList())
    override suspend fun markNotificationsRead() { notifications.replaceAll { it.copy(unread = false) } }
    override suspend fun markNotificationRead(id: Long) { notifications.replaceAll { if (it.id == id) it.copy(unread = false) else it } }

    override suspend fun journal(kind: String?, query: String): List<JournalEvent> {
        val all = listOf(
            JournalEvent("decision", ago(60 * 3), "Nora", "requested changes on Glass Houses v2", "Brighter than I expected, otherwise great.", "accent", "Nora - Night Drive EP", 1, "Glass Houses", 12),
            JournalEvent("comment", ago(60 * 5), "Nora", "commented on Night Drive at 2:28", "Could the last chorus vocal sit a bit lower?", null, "Nora - Night Drive EP", 1, "Night Drive", 11),
            JournalEvent("comment", ago(60 * 4), "You", "replied on Night Drive", "Great, I will keep that level.", null, "Nora - Night Drive EP", 1, "Night Drive", 11),
            JournalEvent("files", ago(60 * 9), "Dropbox", "added 3 files in The Wolves - Debut Album", "", null, "The Wolves - Debut Album", 2),
            JournalEvent("published", ago(60 * 20), "You", "published Night Drive v3", "Warmer low end", null, "Nora - Night Drive EP", 1, "Night Drive", 11),
            JournalEvent("decision", ago(60 * 24 * 6), "Nora", "approved Slow Burn v1", "Perfect.", "good", "Nora - Night Drive EP", 1, "Slow Burn", 13),
        )
        val like = query.trim().lowercase()
        return all.filter { (kind == null || it.kind == kind) && (like.isEmpty() || listOf(it.who, it.text, it.project, it.song, it.detail).joinToString(" ").lowercase().contains(like)) }
    }

    override suspend fun search(query: String): List<SearchHit> {
        val like = query.trim().lowercase()
        if (like.length < 2) return emptyList()
        val out = mutableListOf<SearchHit>()
        projects.filter { it.archivedAt == null && (it.name.lowercase().contains(like) || it.path.lowercase().contains(like)) }
            .forEach { out += SearchHit("Project", it.name, it.path, "#/project/${it.id}") }
        songs.filter { !it.ignored && it.name.lowercase().contains(like) }
            .forEach { out += SearchHit("Song", it.name, "${proj(it.projectId).name} · ${it.status.label.lowercase()}", "#/song/${it.id}") }
        versions.forEach { v -> v.comments.filter { it.body.lowercase().contains(like) }.forEach { out += SearchHit("Comment", it.body.take(120), "${it.author} on ${sng(v.songId).name}", "#/song/${v.songId}") } }
        return out
    }
}

internal data class DemoClientSong(val id: Long, val name: String, val status: SongStatus, val versions: List<DemoVersion>, val sentAt: String)
internal data class DemoVersion(val id: Long, val no: Int, val label: String?, val file: String, val duration: Double, val lufs: Double)
internal data class DemoReference(val id: Long, val label: String, val file: String, val duration: Double, val lufs: Double)
