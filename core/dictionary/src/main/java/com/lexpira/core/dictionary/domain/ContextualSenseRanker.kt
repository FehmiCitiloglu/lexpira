package com.lexpira.core.dictionary.domain

/** Transparent lexical overlap, not a probability or a claim of disambiguation.
 * Stopwords and the headword itself cannot create supporting evidence. */
object ContextualSenseRanker {
    private val stops = setOf("the", "a", "an", "to", "of", "in", "and", "is", "was", "for", "with", "that", "bir", "bu", "ve", "ile")
    private fun tokens(text: String) = Regex("[\\p{L}]{3,}").findAll(text.lowercase(java.util.Locale.ROOT)).map { it.value }.filterNot { it in stops }.toSet()
    fun rank(lookup: DictionaryLookup, sentence: String): List<SenseCandidate> {
        val context = tokens(sentence) - lookup.lemmas.flatMap { tokens(it) }.toSet()
        return lookup.entries.flatMap { entry -> entry.senses.map { sense ->
            val overlap = (tokens(sense.gloss + " " + sense.examples.joinToString(" ") { it.text }) intersect context).sorted()
            SenseCandidate(sense, entry.lemma, if (overlap.isEmpty()) SenseCertainty.UNKNOWN else SenseCertainty.POSSIBLE,
                if (overlap.isEmpty()) emptyList() else listOf("Shared context: " + overlap.joinToString()))
        } }.sortedByDescending { it.evidenceNotes.isNotEmpty() }
    }
}
