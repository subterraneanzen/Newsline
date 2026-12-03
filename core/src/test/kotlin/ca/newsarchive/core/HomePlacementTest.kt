package ca.newsarchive.core

import ca.newsarchive.core.home.HomePlacement
import ca.newsarchive.core.home.HomeSizing
import ca.newsarchive.core.home.HomePlacement.Candidate
import ca.newsarchive.core.home.HomePlacement.Tag
import kotlin.test.Test
import kotlin.test.assertEquals

class HomePlacementTest {
    private val sections = listOf(
        HomePlacement.Place("LOCAL", "CA-SK:regina"), HomePlacement.Place("CA-SK", "CA-SK"),
        HomePlacement.Place("CA", "CA"), HomePlacement.Place("US", "US"),
        HomePlacement.Place("SPACE", "SPACE"), HomePlacement.Updated("UPDATED"), HomePlacement.CatchAll("WORLD"),
    )
    private fun place(vararg t: Tag, versions: Int = 1) = HomePlacement.bestSection(sections, Candidate(1, versions, t.toList()))?.key

    @Test fun mostSpecificPlaceWins() {
        assertEquals("LOCAL", place(Tag("CA-SK:regina", 0.9, false), Tag("CA-SK", 0.9, true), Tag("CA", 0.9, true)))
        assertEquals("CA-SK", place(Tag("CA-SK:saskatoon", 0.9, false), Tag("CA", 0.9, true)))
        assertEquals("CA", place(Tag("CA-ON:ottawa", 0.8, false)))
    }

    @Test fun strongestPlaceWinsAcrossCountries() {
        assertEquals("US", place(Tag("US", 0.9, false), Tag("CA-SK", 0.5, false)))
        assertEquals("CA-SK", place(Tag("US", 0.5, false), Tag("CA-SK", 0.9, false)))
        assertEquals("SPACE", place(Tag("SPACE", 0.8, false), Tag("US", 0.4, false)))
    }

    @Test fun fallbacks() {
        assertEquals("UPDATED", place(Tag("FR", 0.9, false), versions = 3))
        assertEquals("WORLD", place(Tag("FR", 0.9, false)))
        assertEquals("WORLD", place())
    }

    @Test fun eachArticleShownOnce() {
        val a = Candidate(1, 1, listOf(Tag("CA-SK:regina", 0.9, false)))
        val b = Candidate(2, 1, listOf(Tag("CA", 0.9, false)))
        val r = HomePlacement.assign(sections, listOf(a, b, a))
        assertEquals(listOf(1L), r["LOCAL"]); assertEquals(listOf(2L), r["CA"]); assertEquals(emptyList(), r["CA-SK"])
        assertEquals(2, r.values.sumOf { it.size })
    }

    private val withSubject = listOf(
        HomePlacement.Place("LOCAL", "CA-SK:regina"), HomePlacement.Place("CA", "CA"), HomePlacement.Place("US", "US"),
        HomePlacement.Subject("SPACE_DEFENSE", setOf("Space", "Defense & Military"), setOf("SPACE"), setOf("Defense & Military")),
        HomePlacement.CatchAll("WORLD"),
    )
    private fun subject(c: Candidate) = HomePlacement.bestSection(withSubject, c)?.key

    @Test fun subjectBeatsPlaceWhenClear() {
        val us = listOf(Tag("US", 1.0, false))
        assertEquals("SPACE_DEFENSE", subject(Candidate(1, 1, us, listOf(HomePlacement.TopicScore("Defense & Military", 0.7)))))
        assertEquals("SPACE_DEFENSE", subject(Candidate(1, 1, us + Tag("SPACE", 0.8, false))))
        assertEquals("SPACE_DEFENSE", subject(Candidate(1, 1, emptyList(), sourceCategory = "Defense & Military")))
        // A passing mention is not enough: the article stays with its place.
        assertEquals("US", subject(Candidate(1, 1, us, listOf(HomePlacement.TopicScore("Defense & Military", 0.4)))))
        assertEquals("US", subject(Candidate(1, 1, us, listOf(HomePlacement.TopicScore("Politics", 0.9)))))
    }

    @Test fun defenseTopicIsClassified() {
        val t = ca.newsarchive.core.topic.TopicClassifier.classify(
            "Canada orders new submarines for the Royal Canadian Navy",
            listOf("The Department of National Defence said the procurement is the largest in decades."),
        )
        assertEquals("Defense & Military", t.first().topic)
    }

    private val withPublisher = listOf(
        HomePlacement.Place("CA", "CA"), HomePlacement.Place("US", "US"),
        HomePlacement.Publisher("SPACE_DEFENSE", setOf("defensenews.com", "spacenews.com")),
        HomePlacement.CatchAll("WORLD"),
    )
    private fun pub(host: String?, vararg tags: Tag) =
        HomePlacement.bestSection(withPublisher, Candidate(1, 1, tags.toList(), host = host))?.key

    @Test fun publisherSectionTakesOnlyItsOwnPublishers() {
        // Both named publishers land in the section, subdomains and www included, whatever the place.
        assertEquals("SPACE_DEFENSE", pub("www.defensenews.com", Tag("US", 1.0, false)))
        assertEquals("SPACE_DEFENSE", pub("spacenews.com", Tag("CA", 1.0, false)))
        assertEquals("SPACE_DEFENSE", pub("feeds.spacenews.com"))
        // Anyone else keeps their place section, even a space or defense story from another outlet.
        assertEquals("US", pub("www.nasa.gov", Tag("US", 1.0, false)))
        assertEquals("CA", pub("breakingdefense.com", Tag("CA", 0.9, false)))
        assertEquals("WORLD", pub("notdefensenews.com"))
        assertEquals("WORLD", pub(null))
    }

    @Test fun regionsListTheirMainPublishersFirst() {
        val secs = listOf(
            HomePlacement.Place("CA", "CA"), HomePlacement.Place("US", "US"), HomePlacement.Place("C-EU", "C-EU"),
            HomePlacement.Place("C-AS", "C-AS"), HomePlacement.CatchAll("WORLD"),
        )
        fun c(id: Long, host: String, code: String) = Candidate(id, 1, listOf(Tag(code, 0.9, false)), host = host)
        val r = HomePlacement.assign(secs, listOf(
            c(1, "www.cbc.ca", "US"), c(2, "www.ctvnews.ca", "US"), c(3, "www.npr.org", "US"),
            c(4, "www.cnn.com", "US"), c(5, "abcnews.go.com", "US"), c(6, "www.cbc.ca", "CA"),
            c(7, "www.politico.eu", "FR"), c(8, "www.bbc.com", "DE"),
            c(9, "www.japantimes.co.jp", "JP"), c(10, "www.scmp.com", "CN"), c(11, "www.channelnewsasia.com", "SG"),
        ), perSection = 2)
        // CBC and CTV stay off United States, but CBC still shows under Canada; CNN and ABC come before NPR.
        assertEquals(listOf(4L, 5L), r["US"]); assertEquals(listOf(6L), r["CA"])
        // Europe and Asia: chosen publishers first, others after, newest first within each group.
        assertEquals(listOf(8L, 7L), r["C-EU"]); assertEquals(listOf(10L, 11L), r["C-AS"])
        assertEquals(true, ca.newsarchive.core.home.RegionSources.isPrimary("GB", "www.bbc.co.uk"))
    }

    @Test fun onePublisherCantFillASection() {
        val secs = listOf(HomePlacement.Place("US", "US"))
        fun c(id: Long, host: String) = Candidate(id, 1, listOf(Tag("US", 0.9, false)), host = host)
        // Six NBC stories (newest), then CNN, ABC and NPR. Cap 2: NBC gets two, and every other outlet gets in.
        val list = (1L..6L).map { c(it, "www.nbcnews.com") } + listOf(c(7, "www.cnn.com"), c(8, "abcnews.go.com"), c(9, "www.npr.org"))
        val r = HomePlacement.assign(secs, list, sizes = mapOf("US" to 5), publisherCaps = mapOf("US" to 2))
        // Main publishers first (newest first among them), then NPR.
        assertEquals(listOf(1L, 2L, 7L, 8L, 9L), r["US"])
    }

    @Test fun capLeavesRoomEmptyRatherThanFlooding() {
        val secs = listOf(HomePlacement.Place("C-AF", "C-AF"))
        val list = (1L..5L).map { Candidate(it, 1, listOf(Tag("ZA", 0.9, false)), host = "allafrica.com") }
        assertEquals(listOf(1L, 2L), HomePlacement.assign(secs, list, sizes = mapOf("C-AF" to 3), publisherCaps = mapOf("C-AF" to 2))["C-AF"])
    }

    @Test fun localStoriesStayLocalOverTopics() {
        val secs = listOf(
            HomePlacement.Place("LOCAL", "CA-SK:saskatoon"), HomePlacement.Place("CA-SK", "CA-SK"),
            HomePlacement.Subject("BUSINESS", setOf("Business & Economy"), yieldTo = setOf("CA-SK")), HomePlacement.CatchAll("WORLD"),
        )
        val biz = listOf(HomePlacement.TopicScore("Business & Economy", 0.9))
        assertEquals("LOCAL", HomePlacement.bestSection(secs, Candidate(1, 1, listOf(Tag("CA-SK:saskatoon", 0.9, false)), biz))?.key)
        assertEquals("BUSINESS", HomePlacement.bestSection(secs, Candidate(2, 1, listOf(Tag("US", 0.9, false)), biz))?.key)
    }

    @Test fun localSectionsGetMoreRoom() {
        val home = "CA-SK:saskatoon"
        fun p(code: String) = HomePlacement.Place(code, code)
        val local = HomePlacement.Place("LOCAL", home)
        assertEquals(8, HomeSizing.size(local, home)); assertEquals(3, HomeSizing.publisherCap(local, home))
        assertEquals(6, HomeSizing.size(p("CA-SK"), home)); assertEquals(3, HomeSizing.publisherCap(p("CA-SK"), home))
        assertEquals(5, HomeSizing.size(p("CA"), home)); assertEquals(2, HomeSizing.publisherCap(p("CA"), home))
        assertEquals(4, HomeSizing.size(p("US"), home)); assertEquals(3, HomeSizing.size(p("C-ME"), home))
    }

    private val skHome = listOf(
        HomePlacement.Place("LOCAL", "CA-SK:saskatoon", ownTownSourcesOnly = true),
        HomePlacement.Place("CA-SK", "CA-SK"), HomePlacement.Place("CA", "CA"), HomePlacement.CatchAll("WORLD"),
    )

    @Test fun outOfTownStationGoesToProvince() {
        val stoon = listOf(Tag("CA-SK:saskatoon", 1.0, false))
        val cjme = Candidate(1, 1, stoon, host = "cjme.com", sourcePlace = "CA-SK:regina")
        val ckom = Candidate(2, 1, stoon, host = "ckom.com", sourcePlace = "CA-SK:saskatoon")
        val cbc = Candidate(3, 1, stoon, host = "cbc.ca")
        assertEquals("CA-SK", HomePlacement.bestSection(skHome, cjme)?.key)
        assertEquals("LOCAL", HomePlacement.bestSection(skHome, ckom)?.key)
        assertEquals("LOCAL", HomePlacement.bestSection(skHome, cbc)?.key)
    }

    @Test fun sameStoryShownOnceInMostLocalSection() {
        val stoon = listOf(Tag("CA-SK:saskatoon", 1.0, false))
        // Newest first: CJME and paNOW copies are newer than CKOM's, but CKOM's lands in Local and wins.
        val cjme = Candidate(1, 1, stoon, host = "cjme.com", sourcePlace = "CA-SK:regina", sameStoryKeys = listOf("tfire on 20th street"))
        val panow = Candidate(2, 1, stoon, host = "panow.com", sourcePlace = "CA-SK:prince-albert", sameStoryKeys = listOf("s9"))
        val ckom = Candidate(3, 1, stoon, host = "ckom.com", sourcePlace = "CA-SK:saskatoon", sameStoryKeys = listOf("tfire on 20th street", "s9"))
        val other = Candidate(4, 1, stoon, host = "cjme.com", sourcePlace = "CA-SK:regina", sameStoryKeys = listOf("tsomething else entirely"))
        val out = HomePlacement.assign(skHome, listOf(cjme, panow, ckom, other))
        assertEquals(listOf(3L), out["LOCAL"])
        assertEquals(listOf(4L), out["CA-SK"])
    }
}
