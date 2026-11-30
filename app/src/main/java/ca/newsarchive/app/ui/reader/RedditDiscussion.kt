package ca.newsarchive.app.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ca.newsarchive.app.LocalContainer
import ca.newsarchive.app.ui.Fmt
import ca.newsarchive.app.ui.components.openUrl
import ca.newsarchive.core.social.RedditThreads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Threads already looked up this session, so reopening an article doesn't ask Reddit again. */
private object RedditCache {
    val threads = HashMap<String, List<RedditThreads.Thread>>()
}

/**
 * "Discussion on Reddit": threads that link this article, each opening in the Reddit app or browser.
 * Looked up only when the reader scrolls down to it. If Reddit doesn't answer, the list is simply
 * replaced by the search button, which always works.
 */
@Composable
fun RedditDiscussion(articleUrl: String) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    var threads by remember(articleUrl) { mutableStateOf(RedditCache.threads[articleUrl]) }
    var failed by remember(articleUrl) { mutableStateOf(false) }
    LaunchedEffect(articleUrl) {
        if (threads != null) return@LaunchedEffect
        val found = withContext(Dispatchers.IO) {
            runCatching {
                val r = c.http.get(RedditThreads.rssSearchUrl(articleUrl), accept = "application/atom+xml, application/rss+xml, text/xml")
                if (r.ok) RedditThreads.parse(r.text()) else null
            }.getOrNull()
        }
        if (found == null) failed = true else { RedditCache.threads[articleUrl] = found; threads = found }
    }
    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Text("Discussion on Reddit", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        val list = threads
        when {
            list == null && !failed -> Text("Looking for threads…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            list.isNullOrEmpty() -> Text(
                if (failed) "Couldn't reach Reddit just now." else "No Reddit threads link this article yet.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> list.take(6).forEachIndexed { i, t ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(Modifier.fillMaxWidth().clickable { openUrl(ctx, t.url) }.padding(vertical = 8.dp)) {
                    Text(t.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(t.subreddit?.let { "r/$it" }, t.postedAt?.let { Fmt.relative(it) }).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        OutlinedButton(onClick = { openUrl(ctx, RedditThreads.webSearchUrl(articleUrl)) }) { Text("Search Reddit for this article") }
    }
}
