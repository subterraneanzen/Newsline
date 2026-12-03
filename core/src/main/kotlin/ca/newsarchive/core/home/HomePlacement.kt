package ca.newsarchive.core.home

import ca.newsarchive.core.geo.Gazetteer

/**
 * Decides which single home-page section each article belongs to, so an article never appears
 * under more than one header.
 *
 * An article goes to the section that best matches its own place or subject: the place it is most
 * confidently about wins, and within the same chain the most specific section wins (a Regina story
 * goes under Saskatchewan rather than Canada). Articles that match no place section fall back to
 * "Recently updated" (if they changed) and then to the catch-all World / Latest sections.
 */
object HomePlacement {
    sealed interface Section { val key: String }
    /**
     * Shows articles tagged with [code] or any place inside it. With [dropOutsideTeamSports], an article
     * flagged [Candidate.outsideTeamSports] that would land here is left off the home page altogether.
     */
    data class Place(
        override val key: String,
        val code: String,
        val dropOutsideTeamSports: Boolean = false,
        /**
         * The home-place (Local) section: an article from a local station based in a different town
         * ([Candidate.sourcePlace] outside [code], e.g. 980 CJME in Regina when home is Saskatoon) never
         * lands here, so it falls to the province section instead.
         */
        val ownTownSourcesOnly: Boolean = false,
    ) : Section
    /**
     * A subject section (e.g. Space & Defense): shows articles whose topic is one of [topics] (at
     * [minConfidence] or more), that carry one of [placeCodes] (the Space tag), or that come from a
     * publisher in one of [sourceCategories]. A clear subject match beats any place section, so a
     * Pentagon budget story goes here rather than under United States.
     */
    data class Subject(
        override val key: String,
        val topics: Set<String>,
        val placeCodes: Set<String> = emptySet(),
        val sourceCategories: Set<String> = emptySet(),
        val minConfidence: Double = 0.5,
        /**
         * Place codes this subject gives way to: an article tagged (directly) with one of these places, or
         * a place inside one, stays in its place section. Keeps Saskatchewan business or science stories local.
         */
        val yieldTo: Set<String> = emptySet(),
    ) : Section
    /**
     * A section fed by named publishers only: an article belongs here when it was published on one of
     * [hosts] (or a subdomain of one), whatever its subject. Like [Subject], it beats place sections,
     * so a Defense News story about Ottawa stays here rather than appearing under Canada.
     */
    data class Publisher(override val key: String, val hosts: Set<String>) : Section
    data class Updated(override val key: String) : Section
    data class CatchAll(override val key: String) : Section

    data class Tag(val code: String, val confidence: Double, val inferred: Boolean)
    data class TopicScore(val topic: String, val confidence: Double)
    data class Candidate(
        val id: Long,
        val versionCount: Int,
        val tags: List<Tag>,
        val topics: List<TopicScore> = emptyList(),
        val sourceCategory: String? = null,
        /** Host the article was published on, lowercase and without a leading "www." */
        val host: String? = null,
        /** A story about an outside-Saskatchewan city's own team (see OutsideTeamSports). */
        val outsideTeamSports: Boolean = false,
        /** Town a local publisher is based in (its source place code), or null for non-local publishers. */
        val sourcePlace: String? = null,
        /**
         * Keys that mark the same story: its story grouping and its normalized headline. Articles sharing
         * any key appear once on the home page, in the most local section (sister stations such as CKOM,
         * CJME and paNOW post the same story under the same headline).
         */
        val sameStoryKeys: List<String> = emptyList(),
    )

    /** True when [host] is one of [hosts] or a subdomain of one. */
    fun hostMatches(host: String?, hosts: Set<String>): Boolean {
        val h = host?.lowercase()?.removePrefix("www.") ?: return false
        return hosts.any { val w = it.lowercase().removePrefix("www."); h == w || h.endsWith(".$w") }
    }

    /**
     * [candidates] newest first; returns each section's article ids, newest first.
     *
     * Each section shows [sizes] articles (default [perSection]), and no publisher gets more than its
     * [publisherCaps] share of a section (default: no limit). Publishers are taken in turns: first one
     * article from each, then a second from each, and so on, so one busy outlet can't fill a section.
     * In a region with chosen main publishers, theirs are picked (and listed) first.
     */
    fun assign(
        sections: List<Section>,
        candidates: List<Candidate>,
        perSection: Int = 5,
        sizes: Map<String, Int> = emptyMap(),
        publisherCaps: Map<String, Int> = emptyMap(),
    ): Map<String, List<Long>> {
        val all = sections.associate { it.key to ArrayList<Candidate>() }
        val seen = HashSet<Long>()
        val placed = ArrayList<Pair<Candidate, Section>>()
        for (a in candidates) {
            if (!seen.add(a.id)) continue
            val best = bestSection(sections, a) ?: continue
            if (best is Place) {
                if (a.outsideTeamSports && best.dropOutsideTeamSports) continue
                // e.g. a CBC or CTV story about the United States: not shown under United States.
                if (RegionSources.isExcluded(best.code, a.host)) continue
            }
            placed += a to best
        }
        for ((a, best) in dedupeStories(sections, placed)) all.getValue(best.key) += a
        val byKey = sections.associateBy { it.key }
        return all.mapValues { (key, list) ->
            val s = byKey.getValue(key)
            val primary: (Candidate) -> Boolean =
                if (s is Place && RegionSources.ruleFor(s.code) != null) { c -> RegionSources.isPrimary(s.code, c.host) } else { _ -> false }
            pickDiverse(list, primary, sizes[key] ?: perSection, publisherCaps[key] ?: Int.MAX_VALUE).map { it.id }
        }
    }

    /**
     * Keeps one article per story ([Candidate.sameStoryKeys]): the copy in the most local place section
     * (Saskatoon beats Saskatchewan beats Canada), then the newest. Order of [placed] is kept.
     */
    private fun dedupeStories(sections: List<Section>, placed: List<Pair<Candidate, Section>>): List<Pair<Candidate, Section>> {
        if (placed.none { it.first.sameStoryKeys.isNotEmpty() }) return placed
        // Union articles that share any key.
        val parent = IntArray(placed.size) { it }
        fun find(i: Int): Int { var x = i; while (parent[x] != x) { parent[x] = parent[parent[x]]; x = parent[x] }; return x }
        val firstWithKey = HashMap<String, Int>()
        placed.forEachIndexed { i, (a, _) ->
            for (k in a.sameStoryKeys) {
                val j = firstWithKey.putIfAbsent(k, i) ?: continue
                val ri = find(i); val rj = find(j)
                if (ri != rj) parent[maxOf(ri, rj)] = minOf(ri, rj)
            }
        }
        val order = sections.withIndex().associate { it.value.key to it.index }
        fun rank(p: Pair<Candidate, Section>): Double {
            val s = p.second
            return if (s is Place) 1000.0 + (Gazetteer.get(s.code)?.level?.depth ?: 0) * 10 - (order[s.key] ?: 0) * 0.01 else -(order[s.key] ?: 0).toDouble()
        }
        val keep = HashMap<Int, Int>()
        placed.indices.forEach { i ->
            val r = find(i)
            val cur = keep[r]
            if (cur == null || rank(placed[i]) > rank(placed[cur])) keep[r] = i // ties keep the newer (earlier) one
        }
        val kept = keep.values.toHashSet()
        return placed.filterIndexed { i, _ -> i in kept }
    }

    /** Publisher key for the per-publisher cap: the host without "www."; articles with no host are never capped. */
    private fun publisherKey(c: Candidate): String = c.host?.lowercase()?.removePrefix("www.") ?: "#${c.id}"

    /**
     * Picks up to [size] of [list] (newest first), at most [cap] per publisher, taking publishers in turns.
     * [primary] articles are picked before the rest and listed first; each group stays newest first.
     */
    fun pickDiverse(list: List<Candidate>, primary: (Candidate) -> Boolean, size: Int, cap: Int): List<Candidate> {
        val chosen = LinkedHashSet<Candidate>()
        val counts = HashMap<String, Int>()
        val (first, rest) = list.partition(primary)
        for (group in listOf(first, rest)) {
            val maxRound = minOf(cap, group.size)
            for (round in 1..maxRound) {
                for (a in group) {
                    if (chosen.size >= size) break
                    if (a in chosen) continue
                    val k = publisherKey(a)
                    if ((counts[k] ?: 0) < round) { chosen += a; counts[k] = (counts[k] ?: 0) + 1 }
                }
            }
        }
        val firstIds = first.mapTo(HashSet()) { it.id }
        val order = list.withIndex().associate { it.value.id to it.index }
        return chosen.sortedWith(compareBy<Candidate> { if (it.id in firstIds) 0 else 1 }.thenBy { order.getValue(it.id) })
    }

    /** Added to a subject match so it outranks place sections (whose scores stay below ~110). */
    private const val SUBJECT_BONUS = 200.0

    fun bestSection(sections: List<Section>, a: Candidate): Section? {
        // Tags the classifier found directly in the text; inferred parents are implied by the hierarchy.
        val direct = a.tags.filter { !it.inferred }.ifEmpty { a.tags }
        var best: Section? = null
        var bestScore = Double.NEGATIVE_INFINITY
        for (s in sections) {
            val score = when (s) {
                is Place -> if (s.ownTownSourcesOnly && a.sourcePlace != null &&
                    a.sourcePlace != s.code && !Gazetteer.isAncestor(s.code, a.sourcePlace)) null else {
                    val conf = direct.filter { it.code == s.code || Gazetteer.isAncestor(s.code, it.code) }.maxOfOrNull { it.confidence }
                    // Confidence decides between different places; depth breaks ties in favour of the more specific section.
                    conf?.let { it * 100 + (Gazetteer.get(s.code)?.level?.depth ?: 0) }
                }
                is Subject -> if (s.yieldTo.isNotEmpty() && direct.any { t -> s.yieldTo.any { y -> t.code == y || Gazetteer.isAncestor(y, t.code) } }) null else {
                    val conf = listOfNotNull(
                        a.topics.filter { it.topic in s.topics && it.confidence >= s.minConfidence }.maxOfOrNull { it.confidence },
                        a.tags.filter { it.code in s.placeCodes }.maxOfOrNull { it.confidence },
                        if (a.sourceCategory != null && a.sourceCategory in s.sourceCategories) 1.0 else null,
                    ).maxOrNull()
                    conf?.let { SUBJECT_BONUS + it * 100 }
                }
                is Publisher -> if (hostMatches(a.host, s.hosts)) SUBJECT_BONUS + 100.0 else null
                is Updated -> if (a.versionCount >= 2) -1.0 else null
                is CatchAll -> -2.0
            } ?: continue
            if (score > bestScore) { best = s; bestScore = score } // ties keep the earlier section
        }
        return best
    }
}
