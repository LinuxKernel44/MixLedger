package io.github.linuxkernel44.mixledger.ui.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.linuxkernel44.mixledger.data.studio.NotificationDto
import io.github.linuxkernel44.mixledger.ui.components.MxButton
import io.github.linuxkernel44.mixledger.ui.components.MxButtonStyle
import io.github.linuxkernel44.mixledger.ui.components.MxText
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme
import io.github.linuxkernel44.mixledger.ui.util.relativeTime

@Composable
fun AlertsScreen(pad: PaddingValues) {
    val env = LocalStudio.current
    val c = MixTheme.colors
    val res = rememberResource("notifications") { env.repo.notifications() }
    Page(pad) {
        Section("Alerts") {
            MxText("Notifications", style = MixTheme.type.display)
        }
        Loaded(res) { n ->
            if (n.items.isEmpty()) Muted("Nothing yet. You will see client comments, decisions and file changes here.") else FlushCard {
                n.items.forEachIndexed { i, item ->
                    ListRow(
                        item.title,
                        sub = listOfNotNull(item.body.takeIf { it.isNotBlank() }, relativeTime(item.createdAt)).joinToString(" · "),
                        first = i == 0,
                        onClick = target(item)?.let { r -> { env.push(r) } },
                        trailing = { if (item.unread) Box(Modifier.size(9.dp).background(c.accent, CircleShape)) },
                    )
                }
            }
            if (n.unread > 0) MxButton("Mark all as read", { env.run(block = { env.repo.markNotificationsRead() }) }, style = MxButtonStyle.Ghost, small = true)
        }
    }
}

private fun target(n: NotificationDto): Route? = n.songId?.let { Route.Song(it) } ?: n.projectId?.let { Route.Project(it) }
