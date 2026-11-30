package ca.newsarchive.core.social

import ca.newsarchive.core.feed.FeedParser
import java.net.URLEncoder

/**
 * Reddit discussion of a news article. Reddit closed its no-login JSON in 2026, but its RSS search
 * still answers, so threads linking the article are found with `search.rss?q=url:<address>`. That may
 * stop working at any time; [webSearchUrl] (opens in the browser) always works.
 */
object RedditThreads {
    data class Thread(val title: String, val url: String, val subreddit: String?, val postedAt: Long?)

    /** The article address without scheme, "www.", query or fragment — how Reddit's url: search matches best. */
    fun matchKey(articleUrl: String): String =
        articleUrl.substringBefore('#').substringBefore('?')
            .replace(Regex("^https?://"), "").removePrefix("www.").trimEnd('/')

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    fun rssSearchUrl(articleUrl: String): String =
        "https://www.reddit.com/search.rss?q=${enc("url:" + matchKey(articleUrl))}&sort=top&t=all&limit=10"

    fun webSearchUrl(articleUrl: String): String =
        "https://www.reddit.com/search/?q=${enc("url:" + matchKey(articleUrl))}"

    /** Threads in a Reddit search feed (comment pages only), most relevant first, no duplicates. */
    fun parse(xml: String): List<Thread> =
        FeedParser.parse(xml, "https://www.reddit.com/").items.mapNotNull { i ->
            val link = i.link?.takeIf { "/comments/" in it } ?: return@mapNotNull null
            val title = i.title?.trim()?.ifBlank { null } ?: return@mapNotNull null
            val sub = Regex("/r/([^/]+)/").find(link)?.groupValues?.get(1)
                ?: i.categories.firstOrNull()?.removePrefix("r/")
            Thread(title, link.replace("://old.reddit.com", "://www.reddit.com"), sub, i.publishedAt ?: i.updatedAt)
        }.distinctBy { it.url.substringBefore('?') }
}
