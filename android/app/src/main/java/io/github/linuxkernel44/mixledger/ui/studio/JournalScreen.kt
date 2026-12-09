package io.github.linuxkernel44.mixledger.ui.studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import io.github.linuxkernel44.mixledger.data.studio.SearchHit
import io.github.linuxkernel44.mixledger.ui.components.MxChip
import io.github.linuxkernel44.mixledger.ui.components.MxText
import io.github.linuxkernel44.mixledger.ui.components.MxTextField
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme
import kotlinx.coroutines.delay

private val JournalKinds = listOf(null to "All", "comment" to "Comments", "decision" to "Decisions", "published" to "Published", "files" to "Files")

@Composable
fun JournalScreen(pad: PaddingValues) {
    val env = LocalStudio.current
    var kind by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val res = rememberResource("journal", kind, query) { if (query.isNotEmpty()) delay(250); env.repo.journal(kind, query) }
    Page(pad) {
        Section("Studio") { MxText("Session journal", style = MixTheme.type.display) }
        MxTextField(query, { query = it }, placeholder = "Search the journal")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            JournalKinds.forEach { (k, label) -> MxChip(label, kind == k, { kind = k }) }
        }
        Loaded(res) { events ->
            if (events.isEmpty()) Muted("Nothing matches.") else FlushCard { events.forEachIndexed { i, e -> EventRow(e, first = i == 0) } }
        }
    }
}

@Composable
fun SearchScreen(pad: PaddingValues) {
    val env = LocalStudio.current
    var query by rememberSaveable { mutableStateOf("") }
    val res = rememberResource("search", query) { if (query.trim().length < 2) emptyList() else { delay(250); env.repo.search(query) } }
    Page(pad) {
        Section("Search") { MxText("Find anything", style = MixTheme.type.display) }
        MxTextField(query, { query = it }, placeholder = "Projects, songs, comments")
        val hits: List<SearchHit> = res.value.orEmpty()
        when {
            query.trim().length < 2 -> Muted("Type at least two letters.")
            res.value == null && res.error != null -> ErrorNote(res.error, res.reload)
            hits.isEmpty() && !res.loading -> Muted("No results.")
            else -> FlushCard {
                hits.forEachIndexed { i, h ->
                    ListRow(h.title, sub = "${h.type} · ${h.sub}", first = i == 0, onClick = h.target?.let { t ->
                        { env.push(when (t) { is SearchHit.Target.Project -> Route.Project(t.id); is SearchHit.Target.Song -> Route.Song(t.id) }) }
                    })
                }
            }
        }
    }
}
