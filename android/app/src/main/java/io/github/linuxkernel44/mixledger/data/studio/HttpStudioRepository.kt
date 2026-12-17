package io.github.linuxkernel44.mixledger.data.studio

import io.github.linuxkernel44.mixledger.data.net.ApiClient
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

/** The real server. Paths are relative to the server root, exactly as the web app calls them. */
class HttpStudioRepository(
    private val api: ApiClient,
    private val playbackStore: io.github.linuxkernel44.mixledger.data.player.PlaybackStore? = null,
    private val outbox: io.github.linuxkernel44.mixledger.data.player.Outbox? = null,
) : StudioRepository {
    override val isDemo = false
    override val playback: io.github.linuxkernel44.mixledger.data.player.PlaybackBackend by lazy {
        val live = io.github.linuxkernel44.mixledger.data.player.StudioPlaybackBackend(api, this, scope = "studio@${api.baseUrl.host}:${api.baseUrl.port}")
        val cached = playbackStore?.let { io.github.linuxkernel44.mixledger.data.player.CachingPlaybackBackend(live, it) } ?: live
        outbox?.let { io.github.linuxkernel44.mixledger.data.player.QueuingPlaybackBackend(cached, it, author = { "Engineer" }) } ?: cached
    }

    private suspend inline fun <reified B> post(path: String, body: B?, serializer: kotlinx.serialization.KSerializer<B>) =
        api.post(path, body, serializer, AckResponse.serializer())

    private suspend fun postEmpty(path: String) = api.post(path, null as Unit?, Unit.serializer(), AckResponse.serializer())
    private suspend fun del(path: String) = api.delete(path, AckResponse.serializer())

    private fun q(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    override suspend fun dashboard() = api.get("api/dashboard", Dashboard.serializer())
    override suspend fun markChangesSeen() { postEmpty("api/activity/seen") }

    override suspend fun dropboxStatus() = api.get("api/dropbox/status", DropboxStatus.serializer())
    override suspend fun dropboxConnectUrl(): String =
        checkNotNull(api.post("api/dropbox/connect", null as Unit?, Unit.serializer(), IdResponse.serializer()).url) { "No connect address" }
    override suspend fun dropboxFolders(path: String) = api.get("api/dropbox/folders?path=${q(path)}", DropboxFolders.serializer()).folders

    override suspend fun projects() = api.get("api/projects", ListSerializer(ProjectSummary.serializer()))
    override suspend fun archivedProjects() = api.get("api/projects/archived", ListSerializer(ArchivedProject.serializer()))
    override suspend fun addProject(dropboxPath: String, name: String?) {
        api.post("api/projects", NewProject(dropboxPath, name), NewProject.serializer(), IdResponse.serializer())
    }
    override suspend fun syncProject(id: Long) { postEmpty("api/projects/$id/sync") }
    override suspend fun archiveProject(id: Long, archived: Boolean) { post("api/projects/$id/archive", ArchiveBody(archived), ArchiveBody.serializer()) }
    override suspend fun holdProject(id: Long, hold: Boolean) { post("api/projects/$id/retention-hold", HoldBody(hold), HoldBody.serializer()) }
    override suspend fun removeProject(id: Long) { del("api/projects/$id") }

    override suspend fun project(id: Long) = api.get("api/projects/$id", ProjectDetail.serializer())
    override suspend fun renameProject(id: Long, name: String) {
        api.patch("api/projects/$id", ProjectPatch(name = name), ProjectPatch.serializer(), AckResponse.serializer())
    }
    override suspend fun saveProjectNotes(id: Long, notes: String) {
        api.patch("api/projects/$id", ProjectPatch(notes = notes), ProjectPatch.serializer(), AckResponse.serializer())
    }
    override suspend fun addSong(projectId: Long, name: String) {
        api.post("api/projects/$projectId/songs", NewSong(name), NewSong.serializer(), IdResponse.serializer())
    }

    override suspend fun song(id: Long) = api.get("api/songs/$id", SongDetail.serializer())
    private suspend fun patchSong(id: Long, p: SongPatch) { api.patch("api/songs/$id", p, SongPatch.serializer(), AckResponse.serializer()) }
    override suspend fun setSongStatus(id: Long, status: SongStatus) = patchSong(id, SongPatch(status = status.wire))
    override suspend fun saveSongNotes(id: Long, notes: String) = patchSong(id, SongPatch(notes = notes))
    override suspend fun setSongIgnored(id: Long, ignored: Boolean) = patchSong(id, SongPatch(ignored = ignored))
    override suspend fun deleteSong(id: Long) { del("api/songs/$id") }
    override suspend fun addChecklistItem(songId: Long, label: String) {
        api.post("api/songs/$songId/checklist", NewItem(label), NewItem.serializer(), IdResponse.serializer())
    }
    override suspend fun setChecklistDone(itemId: Long, done: Boolean) {
        api.patch("api/checklist/$itemId", ItemPatch(done = done), ItemPatch.serializer(), AckResponse.serializer())
    }
    override suspend fun deleteChecklistItem(itemId: Long) { del("api/checklist/$itemId") }

    override suspend fun versions(songId: Long) = api.get("api/versions/song/$songId", ListSerializer(VersionDto.serializer()))
    override suspend fun publishVersion(versionId: Long, published: Boolean) { post("api/versions/$versionId/publish", PublishBody(published), PublishBody.serializer()) }
    override suspend fun reply(versionId: Long, parentId: Long?, at: Double, body: String) {
        api.post("api/comments", Reply(versionId, parentId, at, body), Reply.serializer(), IdResponse.serializer())
    }
    override suspend fun answerDecision(versionId: Long, approvalId: Long, body: String) {
        api.post("api/comments", Reply(versionId, approvalId = approvalId, body = body), Reply.serializer(), IdResponse.serializer())
    }
    override suspend fun resolveComment(commentId: Long, resolved: Boolean) {
        api.patch("api/comments/$commentId", ResolveBody(resolved), ResolveBody.serializer(), AckResponse.serializer())
    }
    override suspend fun deleteComment(commentId: Long) { del("api/comments/$commentId") }

    override suspend fun deleteVersion(versionId: Long) { del("api/versions/$versionId") }
    override suspend fun attachVersion(songId: Long, dropboxPath: String, label: String) {
        api.post("api/songs/$songId/versions", AttachVersionBody(dropboxPath, label), AttachVersionBody.serializer(), IdResponse.serializer())
    }
    override suspend fun references(songId: Long) = api.get("api/songs/$songId/references", ListSerializer(ReferenceDto.serializer()))
    override suspend fun addReference(songId: Long, dropboxPath: String, label: String) {
        api.post("api/songs/$songId/references", AttachReferenceBody(dropboxPath, label), AttachReferenceBody.serializer(), IdResponse.serializer())
    }
    override suspend fun publishReference(id: Long, published: Boolean) { post("api/references/$id/publish", PublishRefBody(published), PublishRefBody.serializer()) }
    override suspend fun deleteReference(id: Long) { del("api/references/$id") }
    override suspend fun dropboxBrowse(path: String) = api.get("api/dropbox/browse?path=${q(path)}", DropboxBrowse.serializer())

    override suspend fun links(projectId: Long) = api.get("api/projects/$projectId/links", ListSerializer(LinkDto.serializer()))
    override suspend fun createLink(projectId: Long, label: String, expiresDays: Int?): String =
        api.post("api/projects/$projectId/links", NewLink(label, expiresDays), NewLink.serializer(), Created.serializer()).url.orEmpty()
    override suspend fun createLinkFor(label: String, expiresDays: Int?, projectIds: List<Long>, allProjects: Boolean): String =
        api.post("api/links", NewScopedLink(label, expiresDays, projectIds, allProjects), NewScopedLink.serializer(), Created.serializer()).url.orEmpty()
    override suspend fun allLinks() = api.get("api/links", ListSerializer(LinkDto.serializer()))
    override suspend fun revokeLink(id: Long) { postEmpty("api/links/$id/revoke") }
    override suspend fun restoreLink(id: Long) { postEmpty("api/links/$id/restore") }
    override suspend fun updateLink(id: Long, label: String?, expiresDays: Int?, neverExpires: Boolean, projectIds: List<Long>?, allProjects: Boolean?): LinkDto =
        api.patch("api/links/$id", UpdateLink(label, expiresDays, neverExpires, projectIds, allProjects), UpdateLink.serializer(), LinkDto.serializer())
    override suspend fun deleteLink(id: Long) { del("api/links/$id") }
    override suspend fun visitors(projectId: Long) = api.get("api/projects/$projectId/visitors", ListSerializer(VisitorDto.serializer()))
    override suspend fun deleteVisitor(id: Long) { del("api/visitors/$id") }

    override suspend fun deliveries(projectId: Long) = api.get("api/projects/$projectId/deliveries", ListSerializer(DeliveryDto.serializer()))
    override suspend fun deliverables(projectId: Long) = api.get("api/projects/$projectId/deliverables", Deliverables.serializer())
    override suspend fun createDelivery(projectId: Long, body: NewDelivery): String =
        api.post("api/projects/$projectId/deliveries", body, NewDelivery.serializer(), Created.serializer()).url.orEmpty()
    override suspend fun revokeDelivery(id: Long) { postEmpty("api/deliveries/$id/revoke") }
    override suspend fun deleteDelivery(id: Long) { del("api/deliveries/$id") }

    override suspend fun notifications() = api.get("api/notifications", NotificationsDto.serializer())
    override suspend fun markNotificationsRead() { postEmpty("api/notifications/read") }
    override suspend fun markNotificationRead(id: Long) { postEmpty("api/notifications/$id/read") }
    override suspend fun journal(kind: String?, query: String): List<JournalEvent> {
        val params = buildList { if (kind != null) add("kind=${q(kind)}"); if (query.isNotBlank()) add("q=${q(query.trim())}"); add("limit=150") }
        return api.get("api/journal?" + params.joinToString("&"), ListSerializer(JournalEvent.serializer()))
    }
    override suspend fun search(query: String) = api.get("api/search?q=${q(query.trim())}", ListSerializer(SearchHit.serializer()))

    override suspend fun privacyContact() = api.get("api/settings/privacy", PrivacyDto.serializer()).contact
    override suspend fun setPrivacyContact(contact: String) =
        api.put("api/settings/privacy", PrivacyDto(contact), PrivacyDto.serializer(), PrivacyDto.serializer()).contact
    override suspend fun checklistTemplate() = api.get("api/settings/checklist-template", ChecklistTemplateDto.serializer()).items
    override suspend fun setChecklistTemplate(items: List<String>) =
        api.put("api/settings/checklist-template", ChecklistTemplateDto(items), ChecklistTemplateDto.serializer(), ChecklistTemplateDto.serializer()).items
    override suspend fun exportVisitor(id: Long): String =
        prettyJson.encodeToString(kotlinx.serialization.json.JsonElement.serializer(), api.get("api/visitors/$id/export", kotlinx.serialization.json.JsonElement.serializer()))

    private val prettyJson = kotlinx.serialization.json.Json { prettyPrint = true }
}
