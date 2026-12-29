package ly.anoma.hex.speech

/**
 * Lightweight, offline Devanagari -> Hinglish (Roman Hindi) transliterator.
 *
 * - Leaves all ASCII / English words, digits, URLs, and punctuation untouched.
 * - Uses common Hinglish word overrides for natural texting spelling ("मैं" -> "main", "हूँ" -> "hoon").
 * - Applies basic final/medial schwa deletion for natural consonant endings ("घर" -> "ghar", not "ghara").
 */
internal object Hinglish {
    private val WORD_MAP = mapOf(
        "मैं" to "main", "मै" to "main", "में" to "mein",
        "हूँ" to "hoon", "हूं" to "hoon", "है" to "hai", "हैं" to "hain", "हैँ" to "hain",
        "नहीं" to "nahi", "नही" to "nahi", "ना" to "na", "मत" to "mat",
        "क्या" to "kya", "क्यों" to "kyon", "क्यूं" to "kyun", "क्यूँ" to "kyun",
        "कहाँ" to "kahan", "कहां" to "kahan", "कब" to "kab", "कौन" to "kaun", "कैसे" to "kaise",
        "कैसा" to "kaisa", "कैसी" to "kaisi", "कितना" to "kitna", "कितनी" to "kitni", "कितने" to "kitne",
        "के" to "ke", "की" to "ki", "का" to "ka", "को" to "ko", "से" to "se", "पर" to "par", "पे" to "pe",
        "और" to "aur", "भी" to "bhi", "तो" to "to", "ही" to "hi", "तक" to "tak", "ने" to "ne",
        "यह" to "ye", "ये" to "ye", "वह" to "wo", "वो" to "wo", "इस" to "is", "उस" to "us",
        "इन" to "in", "उन" to "un", "यहाँ" to "yahan", "यहां" to "yahan", "वहाँ" to "wahan", "वहां" to "wahan",
        "था" to "tha", "थी" to "thi", "थे" to "the", "हो" to "ho", "होगा" to "hoga", "होगी" to "hogi", "होंगे" to "honge",
        "हुआ" to "hua", "हुई" to "hui", "हुए" to "hue", "होता" to "hota", "होती" to "hoti", "होते" to "hote",
        "कर" to "kar", "करना" to "karna", "करनी" to "karni", "करने" to "karne",
        "किया" to "kiya", "कीया" to "kiya", "करो" to "karo", "करता" to "karta", "करती" to "karti", "करते" to "karte",
        "रहा" to "raha", "रही" to "rahi", "रहे" to "rahe", "गया" to "gaya", "गयी" to "gayi", "गई" to "gayi", "गए" to "gaye",
        "आया" to "aaya", "आई" to "aayi", "आयी" to "aayi", "आए" to "aaye",
        "जा" to "ja", "जाना" to "jana", "जाता" to "jata", "जाती" to "jati", "जाते" to "jate",
        "आ" to "aa", "आना" to "aana", "आता" to "aata", "आती" to "aati", "आते" to "aate",
        "मुझे" to "mujhe", "मुझको" to "mujhko", "मेरा" to "mera", "मेरी" to "meri", "मेरे" to "mere",
        "तुम" to "tum", "तुम्हें" to "tumhein", "तुम्हारा" to "tumhara", "तुम्हारी" to "tumhari", "तुम्हारे" to "tumhare",
        "तू" to "tu", "तुझे" to "tujhe", "तेरा" to "tera", "तेरी" to "teri", "तेरे" to "tere",
        "आप" to "aap", "आपको" to "aapko", "आपका" to "aapka", "आपकी" to "aapki", "आपके" to "aapke",
        "हम" to "hum", "हमें" to "humein", "हमारा" to "hamara", "हमारी" to "hamari", "हमारे" to "hamare",
        "उसका" to "uska", "उसकी" to "uski", "उसके" to "uske", "उसको" to "usko", "उसे" to "use",
        "इसका" to "iska", "इसकी" to "iski", "इसके" to "iske", "इसको" to "isko", "इसे" to "ise",
        "उनका" to "unka", "उनकी" to "unki", "उनके" to "unke", "उनको" to "unko", "उन्हें" to "unhein",
        "अच्छा" to "accha", "अच्छी" to "acchi", "अच्छे" to "acche",
        "ठीक" to "theek", "सही" to "sahi", "गलत" to "galat",
        "हाँ" to "haan", "हां" to "haan", "जी" to "ji", "भाई" to "bhai", "यार" to "yaar", "दोस्त" to "dost",
        "अभी" to "abhi", "अब" to "ab", "आज" to "aaj", "कल" to "kal", "परसों" to "parson", "फिर" to "phir",
        "सब" to "sab", "कुछ" to "kuch", "बहुत" to "bahut", "थोड़ा" to "thoda", "थोड़ी" to "thodi", "थोड़े" to "thode",
        "ज्यादा" to "zyada", "ज़्यादा" to "zyada", "कम" to "kam", "बड़ा" to "bada", "बड़ी" to "badi", "बड़े" to "bade",
        "छोटा" to "chhota", "छोटी" to "chhoti", "छोटे" to "chhote", "नया" to "naya", "नयी" to "nayi", "नए" to "nae",
        "वाला" to "wala", "वाली" to "wali", "वाले" to "wale", "लिए" to "liye", "लिये" to "liye",
        "साथ" to "saath", "बात" to "baat", "काम" to "kaam", "नाम" to "naam", "टाइम" to "time", "फ़ोन" to "phone",
        "फोन" to "phone", "घर" to "ghar", "दिन" to "din", "रात" to "raat", "सुबह" to "subah", "शाम" to "shaam",
        "दिया" to "diya", "दिये" to "diye", "दिए" to "diye", "लिया" to "liya", "लिये" to "liye", "लिए" to "liye",
        "देना" to "dena", "लेना" to "lena", "बोल" to "bol", "बोला" to "bola", "बोलना" to "bolna",
        "सुन" to "sun", "सुना" to "suna", "देख" to "dekh", "देखा" to "dekha", "देखना" to "dekhna",
        "चल" to "chal", "चलो" to "chalo", "चलते" to "chalte", "मिल" to "mil", "मिलते" to "milte",
        "रख" to "rakh", "रखा" to "rakha", "पता" to "pata", "चाहिए" to "chahiye", "सकता" to "sakta", "सकती" to "sakti", "सकते" to "sakte",
        "लेकिन" to "lekin", "मगर" to "magar", "क्योंकि" to "kyunki", "अगर" to "agar", "जब" to "jab", "तब" to "tab",
        "कभी" to "kabhi", "हमेशा" to "hamesha", "पहले" to "pehle", "बाद" to "baad", "पास" to "paas", "दूर" to "door",
        "अंदर" to "andar", "बाहर" to "bahar", "ऊपर" to "upar", "नीचे" to "neeche", "आगे" to "aage", "पीछे" to "peeche",
        "बस" to "bas", "सिर्फ" to "sirf", "ज़रा" to "zara", "जरा" to "zara", "चाय" to "chai", "पानी" to "paani",
        "खाना" to "khana", "खाया" to "khaya", "पीना" to "peena", "पिया" to "piya", "सोना" to "sona", "सोया" to "soya",
        "आदमी" to "aadmi", "लोग" to "log", "पैसा" to "paisa", "पैसे" to "paise", "वीडियो" to "video", "मूवी" to "movie",
        "कृपया" to "kripya", "धन्यवाद" to "dhanyawad", "शुक्रिया" to "shukriya", "नमस्ते" to "namaste", "अलविदा" to "alvida",
    )

    private val VOWELS = mapOf(
        'अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "ee",
        'उ' to "u", 'ऊ' to "oo", 'ऋ' to "ri",
        'ए' to "e", 'ऐ' to "ai", 'ओ' to "o", 'औ' to "au",
    )

    private val MATRAS = mapOf(
        'ा' to "a", 'ि' to "i", 'ी' to "i",
        'ु' to "u", 'ू' to "u", 'ृ' to "ri",
        'े' to "e", 'ै' to "ai", 'ो' to "o", 'ौ' to "au",
        'ॅ' to "e", 'ॉ' to "o",
    )

    private val CONSONANTS = mapOf(
        'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'ङ' to "ng",
        'च' to "ch", 'छ' to "chh", 'ज' to "j", 'झ' to "jh", 'ञ' to "ny",
        'ट' to "t", 'ठ' to "th", 'ड' to "d", 'ढ' to "dh", 'ण' to "n",
        'त' to "t", 'थ' to "th", 'द' to "d", 'ध' to "dh", 'न' to "n",
        'प' to "p", 'फ' to "ph", 'ब' to "b", 'भ' to "bh", 'म' to "m",
        'य' to "y", 'र' to "r", 'ल' to "l", 'ळ' to "l", 'व' to "v",
        'श' to "sh", 'ष' to "sh", 'स' to "s", 'ह' to "h",
        // Precomposed nukta forms
        'क़' to "q", 'ख़' to "kh", 'ग़' to "gh", 'ज़' to "z", 'ड़' to "r", 'ढ़' to "rh", 'फ़' to "f", 'य़' to "y",
    )

    private val NUKTA_MAP = mapOf(
        'क' to "q", 'ख' to "kh", 'ग' to "gh", 'ज' to "z",
        'ड' to "r", 'ढ' to "rh", 'फ' to "f", 'य' to "y",
    )

    private val DIGITS = mapOf(
        '०' to '0', '१' to '1', '२' to '2', '३' to '3', '४' to '4',
        '५' to '5', '६' to '6', '७' to '7', '८' to '8', '९' to '9',
    )

    fun transliterate(input: String): String {
        if (input.isEmpty() || !containsDevanagari(input)) return input
        val out = StringBuilder(input.length + 16)
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (isDevanagari(c)) {
                val start = i
                while (i < input.length && isDevanagari(input[i])) i++
                val token = input.substring(start, i)
                out.append(transliterateWord(token))
            } else {
                when (c) {
                    '।' -> out.append('.')
                    '॥' -> out.append('.')
                    else -> out.append(c)
                }
                i++
            }
        }
        return out.toString()
    }

    private fun isDevanagari(c: Char): Boolean = c in '\u0900'..'\u097F' && c != '।' && c != '॥'

    private fun containsDevanagari(s: String): Boolean = s.any { it in '\u0900'..'\u097F' }

    private fun transliterateWord(word: String): String {
        WORD_MAP[word]?.let { return it }

        val sb = StringBuilder(word.length * 2)
        var i = 0
        while (i < word.length) {
            val c = word[i]
            when {
                c in DIGITS -> { sb.append(DIGITS[c]); i++ }
                c in VOWELS -> { sb.append(VOWELS[c]); i++ }
                c in CONSONANTS -> {
                    val hasNukta = i + 1 < word.length && word[i + 1] == '\u093C' // ़
                    val cons = if (hasNukta) {
                        i++
                        NUKTA_MAP[c] ?: CONSONANTS[c]!!
                    } else {
                        CONSONANTS[c]!!
                    }
                    sb.append(cons)
                    val next = if (i + 1 < word.length) word[i + 1] else null
                    when {
                        next == '\u094D' -> { // halant (virama): no inherent vowel
                            i += 2
                        }
                        next != null && next in MATRAS -> {
                            sb.append(MATRAS[next])
                            i += 2
                        }
                        next == '\u0902' || next == '\u0901' -> { // anusvara / chandrabindu
                            val isFinal = i + 2 >= word.length
                            sb.append(if (isFinal) "n" else "an")
                            i += 2
                        }
                        next == null -> {
                            // Schwa deletion at word end (e.g. घर -> ghar, कमल -> kamal)
                            i++
                        }
                        else -> {
                            sb.append('a')
                            i++
                        }
                    }
                }
                c == '\u0902' || c == '\u0901' -> { sb.append('n'); i++ }
                c == '\u0903' -> { sb.append('h'); i++ }
                c in MATRAS -> { sb.append(MATRAS[c]); i++ }
                c == '\u094D' || c == '\u093C' -> { i++ }
                else -> { sb.append(c); i++ }
            }
        }
        return sb.toString()
    }
}
