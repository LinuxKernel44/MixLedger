package io.github.linuxkernel44.mixledger.data.studio

/** Everything the studio screens read and change. One implementation talks to the server, one serves sample data. */
interface StudioRepository {
    /** True for the offline demo: the UI hides what needs a real server (copying private links still works). */
    val isDemo: Boolean

    /** Streams, waveforms and comments for the audio player. */
    val playback: io.github.linuxkernel44.mixledger.data.player.PlaybackBackend

    suspend fun dashboard(): Dashboard
    suspend fun markChangesSeen()

    suspend fun dropboxStatus(): DropboxStatus
    suspend fun dropboxConnectUrl(): String
    suspend fun dropboxFolders(path: String): List<DropboxFolder>

    suspend fun projects(): List<ProjectSummary>
    suspend fun archivedProjects(): List<ArchivedProject>
    suspend fun addProject(dropboxPath: String, name: String?)
    suspend fun syncProject(id: Long)
    suspend fun archiveProject(id: Long, archived: Boolean)
    suspend fun holdProject(id: Long, hold: Boolean)
    suspend fun removeProject(id: Long)

    suspend fun project(id: Long): ProjectDetail
    suspend fun renameProject(id: Long, name: String)
    suspend fun saveProjectNotes(id: Long, notes: String)
    suspend fun addSong(projectId: Long, name: String)

    suspend fun song(id: Long): SongDetail
    suspend fun setSongStatus(id: Long, status: SongStatus)
    suspend fun saveSongNotes(id: Long, notes: String)
    suspend fun setSongIgnored(id: Long, ignored: Boolean)
    suspend fun deleteSong(id: Long)
    suspend fun addChecklistItem(songId: Long, label: String)
    suspend fun setChecklistDone(itemId: Long, done: Boolean)
    suspend fun deleteChecklistItem(itemId: Long)

    suspend fun versions(songId: Long): List<VersionDto>
    suspend fun publishVersion(versionId: Long, published: Boolean)
    suspend fun reply(versionId: Long, parentId: Long?, at: Double, body: String)
    /** Answers a client's decision (approval or change request); the client reads it as an Engineer comment in the player. */
    suspend fun answerDecision(versionId: Long, approvalId: Long, body: String)
    suspend fun resolveComment(commentId: Long, resolved: Boolean)
    suspend fun deleteComment(commentId: Long)

    suspend fun deleteVersion(versionId: Long)
    suspend fun attachVersion(songId: Long, dropboxPath: String, label: String)
    suspend fun references(songId: Long): List<ReferenceDto>
    suspend fun addReference(songId: Long, dropboxPath: String, label: String)
    suspend fun publishReference(id: Long, published: Boolean)
    suspend fun deleteReference(id: Long)
    suspend fun dropboxBrowse(path: String): DropboxBrowse

    suspend fun links(projectId: Long): List<LinkDto>
    suspend fun createLink(projectId: Long, label: String, expiresDays: Int?): String
    /** A link that opens several projects, or every project (also the ones added later). Returns its URL. */
    suspend fun createLinkFor(label: String, expiresDays: Int?, projectIds: List<Long>, allProjects: Boolean): String
    /** Every client link of every project, newest first (the Links screen). */
    suspend fun allLinks(): List<LinkDto>
    suspend fun revokeLink(id: Long)
    /** Turns a link that was turned off back on; the same URL works again. */
    suspend fun restoreLink(id: Long)
    /**
     * Renames a link, moves its expiry and/or changes the projects it opens; the URL never changes. [expiresDays] counts from
     * now, [neverExpires] removes the date, [projectIds] replaces the projects, [allProjects] opens every project. `null` leaves a field as it is.
     */
    suspend fun updateLink(
        id: Long, label: String?, expiresDays: Int?, neverExpires: Boolean,
        projectIds: List<Long>? = null, allProjects: Boolean? = null,
    ): LinkDto
    suspend fun deleteLink(id: Long)
    suspend fun visitors(projectId: Long): List<VisitorDto>
    suspend fun deleteVisitor(id: Long)

    suspend fun deliveries(projectId: Long): List<DeliveryDto>
    suspend fun deliverables(projectId: Long): Deliverables
    suspend fun createDelivery(projectId: Long, body: NewDelivery): String
    suspend fun revokeDelivery(id: Long)
    suspend fun deleteDelivery(id: Long)

    suspend fun notifications(): NotificationsDto
    suspend fun markNotificationsRead()
    suspend fun markNotificationRead(id: Long)
    suspend fun journal(kind: String?, query: String): List<JournalEvent>
    suspend fun search(query: String): List<SearchHit>

    // ---- settings ----
    /** The contact shown on the private pages' privacy notice (an email or a link). Empty when none is set. */
    suspend fun privacyContact(): String
    suspend fun setPrivacyContact(contact: String): String

    /** The checklist every new song starts with. */
    suspend fun checklistTemplate(): List<String>
    suspend fun setChecklistTemplate(items: List<String>): List<String>

    /** Everything stored about one visitor, as pretty JSON, for a data access request. */
    suspend fun exportVisitor(id: Long): String
}
