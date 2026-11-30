package ca.newsarchive.core

import ca.newsarchive.core.social.RedditThreads
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RedditThreadsTest {
    @Test fun buildsSearchAddresses() {
        val u = "https://www.cbc.ca/news/canada/saskatoon/bridge-closure-1.7400000?cmp=rss#x"
        assertEquals("cbc.ca/news/canada/saskatoon/bridge-closure-1.7400000", RedditThreads.matchKey(u))
        assertTrue(RedditThreads.rssSearchUrl(u).startsWith("https://www.reddit.com/search.rss?q=url%3Acbc.ca%2Fnews"))
        assertTrue(RedditThreads.webSearchUrl(u).startsWith("https://www.reddit.com/search/?q=url%3A"))
    }

    @Test fun readsThreadsFromSearchFeed() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?><feed xmlns="http://www.w3.org/2005/Atom">
            <title>search results</title>
            <entry><category term="saskatoon" label="r/saskatoon"/><id>t3_a</id>
              <link href="https://www.reddit.com/r/saskatoon/comments/abc123/bridge_closed_for_winter/"/>
              <updated>2026-11-29T18:00:00+00:00</updated><title>Bridge closed for winter</title></entry>
            <entry><category term="canada" label="r/canada"/><id>t3_b</id>
              <link href="https://www.reddit.com/r/canada/comments/def456/saskatoon_bridge/"/>
              <updated>2026-11-29T19:00:00+00:00</updated><title>Saskatoon bridge</title></entry>
            <entry><id>t5_x</id><link href="https://www.reddit.com/r/saskatoon/"/><title>r/saskatoon</title></entry>
        </feed>"""
        val t = RedditThreads.parse(xml)
        assertEquals(2, t.size)
        assertEquals("saskatoon", t[0].subreddit); assertEquals("Bridge closed for winter", t[0].title)
        assertEquals("canada", t[1].subreddit)
    }
}
