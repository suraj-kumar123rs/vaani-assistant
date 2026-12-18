package com.suraj.vaani

/**
 * Reads a short spoken "haan / nahi" locally (fast, no AI call).
 * Anything longer or mixed goes back to the AI as a normal sentence.
 */
object YesNo {

    enum class Answer { YES, NO, UNKNOWN }

    private val yes = setOf(
        "haan", "han", "haa", "ha", "haanji", "hanji", "ji", "jee", "theek", "thik", "ok", "okay",
        "yes", "yeah", "sahi", "bilkul", "zaroor", "jarur", "kar", "karo", "kardo", "do", "dijiye",
        "kijiye", "lagao", "laga", "lagado", "bhejo", "bhej", "sure",
        "हाँ", "हां", "हा", "हाँजी", "हांजी", "जी", "ठीक", "सही", "बिल्कुल", "ज़रूर", "जरूर",
        "कर", "करो", "कर्दो", "दो", "दीजिए", "दीजिये", "कीजिए", "कीजिये", "लगाओ", "लगा", "लगादो",
        "भेजो", "भेज", "ओके", "यस",
    )

    private val no = setOf(
        "nahi", "nahin", "nhi", "na", "mat", "ruko", "rukiye", "ruk", "cancel", "no",
        "नहीं", "नही", "ना", "मत", "रुको", "रुकिए", "रुक", "कैंसिल",
    )

    private val filler = setOf(
        "hai", "to", "please", "plz", "abhi", "jaldi", "bilkul",
        "है", "हैं", "तो", "प्लीज", "प्लीज़", "अभी", "जल्दी",
    )

    private val noPhrases = listOf("रहने दो", "रहने दीजिए", "rehne do", "rahne do", "chhod do", "छोड़ दो", "छोड़ो")

    fun parse(text: String): Answer {
        val t = text.lowercase()
        if (noPhrases.any { t.contains(it) }) return Answer.NO

        val tokens = t.split(Regex("[\\s,.!?।\"']+")).filter { it.isNotBlank() }
        if (tokens.isEmpty() || tokens.size > 6) return Answer.UNKNOWN

        if (tokens.all { it in no || it in filler } && tokens.any { it in no }) return Answer.NO
        if (tokens.all { it in yes || it in filler } && tokens.any { it in yes }) return Answer.YES
        return Answer.UNKNOWN
    }
}
