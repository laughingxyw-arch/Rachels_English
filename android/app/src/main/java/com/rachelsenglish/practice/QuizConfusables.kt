package com.rachelsenglish.practice

import kotlin.math.abs
import kotlin.random.Random

/**
 * Curated spoken-English confusion clusters for familiar phrases (Lv2 易混辨析).
 * Each cluster contains naturally confusable phrasal verbs, idioms, or collocations
 * matching the same grammatical shape/tense so learners cannot guess by surface clues.
 */
private val CURATED_CONFUSABLE_GROUPS: List<List<String>> = listOf(
    // Core high-frequency phrasal verbs (base / past / -ing / -s)
    listOf("figure out", "find out", "work out", "turn out", "sort out", "point out"),
    listOf("figured out", "found out", "worked out", "turned out", "sorted out", "pointed out"),
    listOf("come up with", "keep up with", "catch up with", "put up with", "get away with"),
    listOf("came up with", "kept up with", "caught up with", "put up with", "got away with"),
    listOf("hang out", "hang on", "hang up", "hold on", "check out"),
    listOf("hang up on you", "give up on you", "walk out on you", "check up on you", "catch up on you"),
    listOf("break up", "make up", "show up", "back up", "split up"),
    listOf("shows up", "shows off", "turns up", "ends up", "holds up"),
    listOf("comes along", "comes around", "comes across", "comes over", "gets along"),
    listOf("coming up", "coming out", "coming over", "coming around", "showing up"),
    listOf("bump into her", "look into her", "run past her", "check in on her", "fall for her"),
    listOf("run into you", "look into you", "check on you", "catch up with you", "count on you"),
    listOf("swinging by", "dropping by", "passing by", "stopping over", "getting by"),
    listOf("pull over", "pull off", "pull through", "pull up", "take over"),
    listOf("go over", "go through", "go ahead", "go along", "go off"),
    listOf("go public", "go viral", "go solo", "go steady", "go blank"),
    listOf("go on the road", "hit the road", "off the grid", "down the road", "on the run"),
    listOf("settle down", "calm down", "slow down", "step down", "back down"),
    listOf("chickened out", "backed out", "freaked out", "dropped out", "burned out"),
    listOf("passed away", "passed out", "passed by", "faded away", "slipped away"),
    listOf("trot out", "bring out", "point out", "try out", "stand out"),
    listOf("clog things up", "mix things up", "clear things up", "mess things up", "wrap things up"),
    listOf("planned out", "mapped out", "sorted out", "laid out", "ruled out"),
    listOf("printed out", "written down", "handed out", "filled out", "checked out"),
    listOf("pick someone up", "drop someone off", "back someone up", "cheer someone up", "set someone up"),
    listOf("chatting up", "catching up with", "cheering up", "opening up to", "keeping up with"),
    listOf("suit up", "dress up", "gear up", "step up", "show up"),
    listOf("turn it up", "turn it down", "turn it off", "turn it around", "keep it up"),
    listOf("don't wait up", "don't stay up", "don't give up", "don't wake up", "don't hold up"),
    listOf("ask her out", "ask her over", "hear her out", "call her out", "help her out"),
    listOf("took her out", "heard her out", "called her out", "asked her over", "helped her out"),
    listOf("started with", "ended with", "dealt with", "stuck with", "came with"),
    listOf("woke up with", "ended up with", "came up with", "caught up with", "kept up with"),
    listOf("work backwards to", "look forward to", "get down to", "come down to", "lead up to"),
    listOf("putting out fires", "putting off plans", "burning bridges", "playing with fire", "cleaning up messes"),
    listOf("put an end to it", "put a stop to it", "put it off", "put up with it", "give in to it"),
    listOf("giving up your Friday night", "giving in on your Friday night", "putting off your Friday night", "passing up your Friday night"),
    listOf("signing them up for", "setting them up with", "backing them up on", "cheering them up for"),
    listOf("pairing them up with", "matching them up with", "setting them up with", "catching them up on"),
    listOf("spin that as", "pass that off as", "take that as", "write that off as"),
    listOf("comes on a little strong", "comes off a little cold", "comes across a little shy", "comes down a little hard"),
    listOf("mack on", "hit on", "count on", "move on", "hang on"),
    listOf("riding with him", "siding with him", "dealing with him", "sticking with him"),
    listOf("roughs me up", "builds me up", "chews me out", "sets me up", "lets me down"),

    // Core make / take / do / keep / pay / call / get collocations
    listOf("make sense", "make sure", "make progress", "make a point", "make a difference"),
    listOf("make it work", "make it happen", "make it up", "make it count", "work it out"),
    listOf("make ends meet", "make a living", "make it work", "cut corners", "break even"),
    listOf("make a big deal of it", "make the most of it", "make fun of it", "make light of it", "make use of it"),
    listOf("made this mistake", "made a mess", "made an excuse", "made a scene", "made a promise"),
    listOf("make this right", "make it clear", "make it even", "make it count", "set it straight"),
    listOf("making change", "making room", "making sense", "making progress", "making time"),
    listOf("make yourself at home", "help yourself to it", "keep it to yourself", "see for yourself"),
    listOf("take the leap", "take a chance", "take the lead", "take a hint", "take the blame"),
    listOf("take my call", "return my call", "miss my call", "take my word", "take my place"),
    listOf("take her off your hands", "get her off your back", "keep her on her toes", "hand her over to you"),
    listOf("take them off your hands", "get them off your back", "keep them on your plate", "hand them over to you"),
    listOf("takes care of the rest", "makes up for the rest", "leaves out the rest", "deals with the rest"),
    listOf("did our job", "kept our word", "held our ground", "played our part", "did our best"),
    listOf("managed to do it", "failed to do it", "happened to do it", "tended to do it", "meant to do it"),
    listOf("pay attention to", "pay tribute to", "pay respect to", "look forward to", "hold on to"),
    listOf("pay for rent", "pay off debt", "pay in cash", "pay the price", "chip in for rent"),
    listOf("call it a day", "call it quits", "call it even", "call it off", "make my day"),
    listOf("call it an early night", "pull an all-nighter", "stay up late", "turn in early"),
    listOf("keep a secret", "keep a promise", "keep in touch", "keep track of", "keep an eye on"),
    listOf("say goodbye to", "get used to", "look forward to", "hold on to", "give in to"),
    listOf("sleep on it", "sleep it off", "think it over", "sit on it", "dwell on it"),
    listOf("have got to", "used to", "ought to", "supposed to", "about to"),
    listOf("beg to", "tend to", "mean to", "dare to", "happen to"),
    listOf("seems like", "sounds like", "feels like", "looks like", "acts like"),
    listOf("works for me", "counts for me", "speaks for me", "stands for me"),
    listOf("work for you", "count for you", "speak for you", "stand for you"),
    listOf("got stuck at work", "got caught at work", "got swamped at work", "got held up at work"),
    listOf("got dumped", "got stood up", "got ghosted", "got turned down", "got let go"),
    listOf("get jealous", "get nervous", "get carried away", "get defensive", "get bitter"),
    listOf("get it on", "get along", "get over it", "get it together", "get away with it"),
    listOf("feel insecure", "feel awkward", "feel overwhelmed", "feel left out", "feel uneasy"),
    listOf("stay productive", "stay focused", "stay sharp", "stay on track", "stay grounded"),
    listOf("staying snappy", "staying sharp", "staying steady", "staying smooth", "staying put"),
    listOf("stays between us", "gets between us", "comes between us", "goes over our heads"),

    // Prepositional & adverbial idioms
    listOf("in case", "in fact", "in time", "in turn", "in charge"),
    listOf("in person", "in public", "in private", "in common", "in general"),
    listOf("in a rush", "in a row", "in a mood", "in a mess", "in a way"),
    listOf("in all seriousness", "in all fairness", "in all honesty", "for all I know", "all things considered"),
    listOf("in my client's defense", "on my client's behalf", "at my client's expense", "to my client's credit"),
    listOf("over time", "on time", "in time", "at times", "all the time"),
    listOf("out of nowhere", "out of hand", "out of place", "out of touch", "out of the blue"),
    listOf("behind your back", "under your nose", "over your head", "off your chest", "on your own"),
    listOf("all over the place", "all of a sudden", "all the way", "in the first place", "out of place"),
    listOf("all in one", "one by one", "all at once", "all in all", "in the long run"),
    listOf("from back to front", "from top to bottom", "from side to side", "from start to finish", "inside out"),
    listOf("right off the bat", "off the top of my head", "out of the blue", "on the spot", "at first glance"),
    listOf("under one condition", "on one condition", "for one reason", "without exception", "at any cost"),
    listOf("on a silver platter", "at face value", "in the same boat", "on the same page", "off the hook"),
    listOf("everything but", "anything but", "nothing but", "all but"),

    // Adjective + preposition & state expressions
    listOf("so done with", "so fed up with", "so used to", "so over", "so sick of"),
    listOf("sick of", "tired of", "fond of", "short of", "proud of"),
    listOf("attracted to", "attached to", "used to", "committed to", "addicted to"),
    listOf("too liberal with", "too strict with", "too careful with", "too stingy with", "too harsh on"),
    listOf("I'm open to ideas", "I'm out of ideas", "I'm sold on the idea", "I'm up for anything"),
    listOf("it's the case", "it's the point", "it's the norm", "it's the rule", "it's a stretch"),
    listOf("up to your interpretation", "up to your standards", "up to your expectations", "beyond your control"),
    listOf("overrated", "understated", "overwhelming", "outdated", "overblown"),
    listOf("something else", "something like that", "nothing much", "someone else"),
    listOf("something like that", "nothing like that", "anything like that", "something along those lines"),
    listOf("a long shot", "a close call", "a sure thing", "a wild guess", "a stretch"),
    listOf("the right fit", "the right call", "the right move", "the right track", "a good match"),
    listOf("a high compliment", "a low blow", "a fair point", "a bold claim", "a close call"),
    listOf("a certain level of", "a whole lot of", "a fair share of", "a great deal of", "a sense of"),
    listOf("hot take", "cold feet", "cheap shot", "long shot", "fair point"),
    listOf("just my two cents", "for what it's worth", "to be honest with you", "if you ask me", "off the record"),
    listOf("to be honest with you", "to tell you the truth", "to put it bluntly", "to make matters worse"),
    listOf("while we're here", "while we're at it", "as far as I know", "now that you mention it"),
    listOf("now here we are", "there you go", "here we go again", "as it turns out"),
    listOf("will be studied", "will be remembered", "will be overlooked", "will be debated", "will go down in history"),
    listOf("all yours", "all set", "all good", "all ears", "all in"),
    listOf("no dice", "no sweat", "no wonder", "no harm done", "no hard feelings"),
    listOf("your move", "your call", "your turn", "your loss", "your bet"),
    listOf("mark my words", "take my word", "read my lips", "mind my words", "save my breath"),
    listOf("wish me luck", "do me a favor", "give me a break", "cut me some slack", "hear me out"),
    listOf("what's your take?", "what's your point?", "what's your call?", "what's the catch?"),
    listOf("what's the story?", "what's the catch?", "what's the deal?", "what's the point?"),
    listOf("what are the odds?", "what's the catch?", "what's the harm?", "what's the rush?"),
    listOf("what's taking so long?", "what's going on here?", "what's holding you up?", "what's eating you?"),
    listOf("how's it going?", "how's that working out?", "what's going on?", "what's been up?"),
    listOf("what have you got?", "what do you say?", "what do you mean?", "what's the deal?")
)

private val COMMON_FUNCTION_WORDS = setOf(
    "a", "an", "the", "my", "your", "his", "her", "our", "their", "this", "that", "these", "those",
    "i", "you", "he", "she", "it", "we", "they", "me", "him", "us", "them"
)

private val PARTICLE_WORDS = setOf(
    "up", "out", "in", "on", "off", "down", "over", "away", "back", "by", "through", "into",
    "with", "to", "for", "of", "at", "about", "around", "along", "across", "it", "you", "me"
)

private fun normalizeOptionKey(raw: String): String =
    raw.trim()
        .replace('’', '\'')
        .replace('‘', '\'')
        .lowercase()
        .trimEnd('.', '!', '?', ' ')

private fun matchTargetSurfaceStyle(candidate: String, target: String): String {
    val trimmed = candidate.trim()
    if (trimmed.isEmpty()) return trimmed
    val targetTrimmed = target.trim()
    val targetUpper = targetTrimmed.firstOrNull()?.isUpperCase() == true
    val keepUpperPrefix = trimmed.startsWith("I ") || trimmed.startsWith("I'") || trimmed == "I" || trimmed.startsWith("A-")
    val cased = when {
        targetUpper && trimmed[0].isLowerCase() -> trimmed.replaceFirstChar { it.uppercaseChar() }
        !targetUpper && !keepUpperPrefix && trimmed[0].isUpperCase() -> trimmed.replaceFirstChar { it.lowercaseChar() }
        else -> trimmed
    }
    val targetIsQuestion = targetTrimmed.endsWith("?")
    return when {
        targetIsQuestion && !cased.endsWith("?") -> "$cased?"
        !targetIsQuestion && cased.endsWith("?") -> cased.trimEnd('?')
        else -> cased
    }
}

private fun optionTokens(raw: String): List<String> =
    normalizeOptionKey(raw)
        .split(Regex("[^a-z0-9']+"))
        .filter { it.isNotEmpty() }

/**
 * Picks 3 high-signal confusable distractors for a familiar expression (Lv2 易混辨析):
 * 1. First pulls from curated spoken-English confusion clusters matching the target's verbatim form
 *    (or canonical phrase), excluding anything equal to the target or already present in the sentence.
 * 2. Fills any remaining slots via structural/morphological similarity across all catalog expressions
 *    (shared head verb, shared particle/preposition, matching word count, punctuation, and suffix).
 */
internal fun pickConfusableDistractors(
    chosen: FlatExpression,
    allExpressions: List<FlatExpression>,
    random: Random = Random.Default
): List<String> {
    val targetText = quizOptionText(chosen.expression)
    val targetKey = normalizeOptionKey(targetText)
    val targetPhraseKey = normalizeOptionKey(chosen.expression.phrase)
    val sentenceLower = chosen.expression.sentence.replace('’', '\'').lowercase()

    fun isSafeDistractor(candRaw: String, already: Set<String>): Boolean {
        val candKey = normalizeOptionKey(candRaw)
        if (candKey.isEmpty() || candKey == targetKey || candKey in already) return false
        // Avoid leaking a distractor that already appears verbatim elsewhere in the prompt sentence.
        if (sentenceLower.isNotEmpty() && candKey.length >= 4 && sentenceLower.contains(candKey)) return false
        return true
    }

    val chosenKeys = mutableSetOf(targetKey)
    val result = mutableListOf<String>()

    // Tier 1: curated confusion clusters
    val curatedMatches = CURATED_CONFUSABLE_GROUPS.filter { group ->
        group.any { item ->
            val key = normalizeOptionKey(item)
            key == targetKey || (targetPhraseKey.isNotEmpty() && key == targetPhraseKey)
        }
    }.flatten().shuffled(random)

    for (cand in curatedMatches) {
        if (result.size >= 3) break
        val styled = matchTargetSurfaceStyle(cand, targetText)
        val key = normalizeOptionKey(styled)
        if (isSafeDistractor(styled, chosenKeys)) {
            chosenKeys.add(key)
            result.add(styled)
        }
    }

    if (result.size >= 3) return result

    // Tier 2: structural & morphological similarity across the catalog
    val targetTokens = optionTokens(targetText)
    val targetFirst = targetTokens.firstOrNull().orEmpty()
    val targetLast = targetTokens.lastOrNull().orEmpty()
    val targetContent = targetTokens.filter { it !in COMMON_FUNCTION_WORDS }.toSet()
    val targetQuestion = targetText.trim().endsWith("?")
    val targetIng = targetTokens.any { it.length > 4 && it.endsWith("ing") }
    val targetEd = targetTokens.any { it.length > 3 && it.endsWith("ed") }
    val targetUpper = targetText.trim().firstOrNull()?.isUpperCase() == true

    val scoredCatalog = allExpressions
        .asSequence()
        .filter { cand ->
            val candPhraseKey = normalizeOptionKey(cand.expression.phrase)
            val samePhrase = targetPhraseKey.isNotEmpty() && candPhraseKey == targetPhraseKey
            !samePhrase
        }
        .map { cand -> quizOptionText(cand.expression) }
        .distinctBy { normalizeOptionKey(it) }
        .filter { isSafeDistractor(it, chosenKeys) }
        .map { candText ->
            val tokens = optionTokens(candText)
            var score = 0
            if (tokens.firstOrNull() == targetFirst && targetFirst.isNotEmpty()) score += 6
            if (tokens.lastOrNull() == targetLast && targetLast in PARTICLE_WORDS) score += 5
            val contentOverlap = tokens.count { it in targetContent }
            score += contentOverlap * 4
            val wcDiff = abs(tokens.size - targetTokens.size)
            score += when (wcDiff) {
                0 -> 3
                1 -> 1
                2 -> 0
                else -> -3
            }
            val candQuestion = candText.trim().endsWith("?")
            score += if (candQuestion == targetQuestion) 4 else -4
            val candIng = tokens.any { it.length > 4 && it.endsWith("ing") }
            val candEd = tokens.any { it.length > 3 && it.endsWith("ed") }
            if (targetIng && candIng) score += 3
            if (targetEd && candEd) score += 3
            val candUpper = candText.trim().firstOrNull()?.isUpperCase() == true
            if (candUpper == targetUpper) score += 1
            candText to score
        }
        .sortedByDescending { it.second }
        .toList()

    val needed = 3 - result.size
    val topSlice = scoredCatalog.take(maxOf(needed * 2, 6)).shuffled(random)
    for ((candText, _) in topSlice) {
        if (result.size >= 3) break
        val key = normalizeOptionKey(candText)
        if (key !in chosenKeys) {
            chosenKeys.add(key)
            result.add(candText)
        }
    }
    // Safety net if catalog is very small in tests
    if (result.size < 3) {
        for ((candText, _) in scoredCatalog) {
            if (result.size >= 3) break
            val key = normalizeOptionKey(candText)
            if (key !in chosenKeys) {
                chosenKeys.add(key)
                result.add(candText)
            }
        }
    }
    return result
}
