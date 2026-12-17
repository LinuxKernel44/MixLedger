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
            if (n.unread > 0) MxButton("Mark all as read", { env.run(block = { env.repo.markNotificationsRead() }) }, style = MxButtonStyle.Ghost, small = true)
            if (n.items.isEmpty()) Muted("Nothing yet. You will see client comments, decisions and file changes here.") else FlushCard {
                n.items.forEachIndexed { i, item ->
                    ListRow(
                        item.title,
                        sub = listOfNotNull(item.body.takeIf { it.isNotBlank() }, relativeTime(item.createdAt)).joinToString(" · "),
                        first = i == 0,
                        onClick = if (item.unread || target(item) != null) ({
                            // Opening a notification reads it; a failed call (offline) must not stop you from opening the song.
                            if (item.unread) env.run(block = { runCatching { env.repo.markNotificationRead(item.id) } })
                            target(item)?.let { env.push(it) }
                        }) else null,
                        trailing = { if (item.unread) Box(Modifier.size(9.dp).background(c.accent, CircleShape)) },
                    )
                }
            }
        }
    }
}

private fun target(n: NotificationDto): Route? = n.songId?.let { Route.Song(it) } ?: n.projectId?.let { Route.Project(it) }
