package com.bookphone.app.data.translate

import java.util.Locale

object EnglishLemmatizer {

    private val irregulars: Map<String, String> = mapOf(
        // Be / Have / Do / Modals
        "am" to "be", "is" to "be", "are" to "be", "was" to "be", "were" to "be", "been" to "be", "being" to "be",
        "has" to "have", "had" to "have", "having" to "have",
        "does" to "do", "did" to "do", "done" to "do", "doing" to "do",
        "won't" to "will", "can't" to "can", "shan't" to "shall",
        // Irregular verbs
        "arose" to "arise", "arisen" to "arise",
        "awoke" to "awake", "awoken" to "awake",
        "bore" to "bear", "borne" to "bear", "born" to "bear",
        "beat" to "beat", "beaten" to "beat",
        "became" to "become",
        "began" to "begin", "begun" to "begin",
        "bent" to "bend",
        "bet" to "bet",
        "bade" to "bid", "bidden" to "bid",
        "bound" to "bind",
        "bit" to "bite", "bitten" to "bite",
        "bled" to "bleed",
        "blew" to "blow", "blown" to "blow",
        "broke" to "break", "broken" to "break",
        "bred" to "breed",
        "brought" to "bring",
        "built" to "build",
        "burnt" to "burn",
        "burst" to "burst",
        "bought" to "buy",
        "caught" to "catch",
        "chose" to "choose", "chosen" to "choose",
        "clung" to "cling",
        "came" to "come",
        "crept" to "creep",
        "cut" to "cut",
        "dealt" to "deal",
        "dug" to "dig",
        "dove" to "dive",
        "drew" to "draw", "drawn" to "draw",
        "dreamt" to "dream",
        "drank" to "drink", "drunk" to "drink",
        "drove" to "drive", "driven" to "drive",
        "dwelt" to "dwell",
        "ate" to "eat", "eaten" to "eat",
        "fell" to "fall", "fallen" to "fall",
        "fed" to "feed",
        "felt" to "feel",
        "fought" to "fight",
        "found" to "find",
        "fled" to "flee",
        "flung" to "fling",
        "flew" to "fly", "flown" to "fly",
        "forbade" to "forbid", "forbidden" to "forbid",
        "forgot" to "forget", "forgotten" to "forget",
        "forgave" to "forgive", "forgiven" to "forgive",
        "forsook" to "forsake", "forsaken" to "forsake",
        "froze" to "freeze", "frozen" to "freeze",
        "got" to "get", "gotten" to "get",
        "gave" to "give", "given" to "give",
        "went" to "go", "gone" to "go",
        "ground" to "grind",
        "grew" to "grow", "grown" to "grow",
        "hung" to "hang",
        "heard" to "hear",
        "hid" to "hide", "hidden" to "hide",
        "held" to "hold",
        "kept" to "keep",
        "knelt" to "kneel",
        "knew" to "know", "known" to "know",
        "laid" to "lay",
        "led" to "lead",
        "leant" to "lean",
        "leapt" to "leap",
        "learnt" to "learn",
        "left" to "leave",
        "lent" to "lend",
        "lain" to "lie", "lying" to "lie",
        "lit" to "light",
        "lost" to "lose",
        "made" to "make",
        "meant" to "mean",
        "met" to "meet",
        "mistook" to "mistake", "mistaken" to "mistake",
        "overcame" to "overcome",
        "overtook" to "overtake", "overtaken" to "overtake",
        "paid" to "pay",
        "proven" to "prove",
        "ran" to "run",
        "said" to "say",
        "saw" to "see", "seen" to "see",
        "sought" to "seek",
        "sold" to "sell",
        "sent" to "send",
        "shook" to "shake", "shaken" to "shake",
        "shone" to "shine",
        "shot" to "shoot",
        "shown" to "show",
        "shrank" to "shrink", "shrunk" to "shrink",
        "sang" to "sing", "sung" to "sing",
        "sank" to "sink", "sunk" to "sink",
        "sat" to "sit",
        "slew" to "slay", "slain" to "slay",
        "slept" to "sleep",
        "slid" to "slide",
        "slung" to "sling",
        "slunk" to "slink",
        "smelt" to "smell",
        "sown" to "sow",
        "spoke" to "speak", "spoken" to "speak",
        "sped" to "speed",
        "spelt" to "spell",
        "spent" to "spend",
        "spilt" to "spill",
        "spun" to "spin",
        "spat" to "spit",
        "spoilt" to "spoil",
        "sprang" to "spring", "sprung" to "spring",
        "stood" to "stand",
        "stole" to "steal", "stolen" to "steal",
        "stuck" to "stick",
        "stung" to "sting",
        "stank" to "stink", "stunk" to "stink",
        "strode" to "stride", "stridden" to "stride",
        "struck" to "strike", "stricken" to "strike",
        "strung" to "string",
        "strove" to "strive", "striven" to "strive",
        "swore" to "swear", "sworn" to "swear",
        "swept" to "sweep",
        "swollen" to "swell",
        "swam" to "swim", "swum" to "swim",
        "swung" to "swing",
        "took" to "take", "taken" to "take",
        "taught" to "teach",
        "tore" to "tear", "torn" to "tear",
        "told" to "tell",
        "thought" to "think",
        "threw" to "throw", "thrown" to "throw",
        "trod" to "tread", "trodden" to "tread",
        "underwent" to "undergo", "undergone" to "undergo",
        "understood" to "understand",
        "undertook" to "undertake", "undertaken" to "undertake",
        "woke" to "wake", "woken" to "wake",
        "wore" to "wear", "worn" to "wear",
        "wove" to "weave", "woven" to "weave",
        "wept" to "weep",
        "won" to "win",
        "wound" to "wind",
        "withdrew" to "withdraw", "withdrawn" to "withdraw",
        "withheld" to "withhold",
        "withstood" to "withstand",
        "wrung" to "wring",
        "wrote" to "write", "written" to "write",
        // Irregular nouns
        "men" to "man", "women" to "woman", "children" to "child",
        "feet" to "foot", "teeth" to "tooth", "geese" to "goose",
        "mice" to "mouse", "lice" to "louse", "oxen" to "ox",
        "people" to "person", "knives" to "knife", "wives" to "wife",
        "lives" to "life", "leaves" to "leaf", "wolves" to "wolf",
        "thieves" to "thief", "halves" to "half", "shelves" to "shelf",
        "calves" to "calf", "elves" to "elf", "loaves" to "loaf",
        "phenomena" to "phenomenon", "criteria" to "criterion",
        "cacti" to "cactus", "fungi" to "fungus", "nuclei" to "nucleus",
        "analyses" to "analysis", "crises" to "crisis", "theses" to "thesis",
        // Irregular adjectives/adverbs
        "better" to "good", "best" to "good",
        "worse" to "bad", "worst" to "bad",
        "farther" to "far", "farthest" to "far", "further" to "far", "furthest" to "far",
        "elder" to "old", "eldest" to "old",
        "less" to "little", "least" to "little"
    )

    fun cleanWord(raw: String): String {
        val normalized = raw
            .replace('\u2019', '\'')
            .replace('\u2018', '\'')
            .trim { ch -> !ch.isLetter() && ch != '\'' && ch != '-' }
            .trim('\'', '-')
        return normalized.lowercase(Locale.ROOT)
    }

    fun candidates(rawWord: String): List<String> {
        val w = cleanWord(rawWord)
        if (w.isEmpty()) return emptyList()

        val result = LinkedHashSet<String>()
        result.add(w)

        // Strip English contractions / possessives
        val contractionStripped = when {
            w.endsWith("'s") && w.length > 3 -> w.dropLast(2)
            w.endsWith("n't") && w.length > 4 -> w.dropLast(3)
            w.endsWith("'ll") && w.length > 4 -> w.dropLast(3)
            w.endsWith("'ve") && w.length > 4 -> w.dropLast(3)
            w.endsWith("'re") && w.length > 4 -> w.dropLast(3)
            w.endsWith("'d") && w.length > 3 -> w.dropLast(2)
            w.endsWith("'m") && w.length > 3 -> w.dropLast(2)
            else -> null
        }
        if (contractionStripped != null) {
            result.add(contractionStripped)
        }

        val base = contractionStripped ?: w

        // Irregular lookup
        irregulars[base]?.let { result.add(it) }

        // Plurals & 3rd person singular
        if (base.endsWith("ies") && base.length > 4) {
            result.add(base.dropLast(3) + "y")
        }
        if (base.endsWith("ves") && base.length > 4) {
            result.add(base.dropLast(3) + "f")
            result.add(base.dropLast(3) + "fe")
        }
        if (base.endsWith("es") && base.length > 3) {
            result.add(base.dropLast(2))
            result.add(base.dropLast(1))
        }
        if (base.endsWith("s") && !base.endsWith("ss") && base.length > 3) {
            result.add(base.dropLast(1))
        }

        // Past tense / participle (-ed, -ied)
        if (base.endsWith("ied") && base.length > 4) {
            result.add(base.dropLast(3) + "y")
        }
        if (base.endsWith("ed") && base.length > 4) {
            val stem = base.dropLast(2)
            result.add(stem)
            result.add(stem + "e")
            if (stem.length >= 3 && stem[stem.length - 1] == stem[stem.length - 2]) {
                result.add(stem.dropLast(1))
            }
        }

        // Present participle / gerund (-ing)
        if (base.endsWith("ying") && base.length > 5) {
            result.add(base.dropLast(4) + "ie")
        }
        if (base.endsWith("ing") && base.length > 5) {
            val stem = base.dropLast(3)
            result.add(stem)
            result.add(stem + "e")
            if (stem.length >= 3 && stem[stem.length - 1] == stem[stem.length - 2]) {
                result.add(stem.dropLast(1))
            }
        }

        // Comparatives & superlatives (-er, -est, -ier, -iest)
        if (base.endsWith("ier") && base.length > 4) result.add(base.dropLast(3) + "y")
        if (base.endsWith("iest") && base.length > 5) result.add(base.dropLast(4) + "y")
        if (base.endsWith("er") && base.length > 4) {
            val stem = base.dropLast(2)
            result.add(stem)
            result.add(stem + "e")
            if (stem.length >= 3 && stem[stem.length - 1] == stem[stem.length - 2]) {
                result.add(stem.dropLast(1))
            }
        }
        if (base.endsWith("est") && base.length > 5) {
            val stem = base.dropLast(3)
            result.add(stem)
            result.add(stem + "e")
            if (stem.length >= 3 && stem[stem.length - 1] == stem[stem.length - 2]) {
                result.add(stem.dropLast(1))
            }
        }

        // Adverbs (-ly, -ily)
        if (base.endsWith("ily") && base.length > 5) {
            result.add(base.dropLast(3) + "y")
        }
        if (base.endsWith("ly") && base.length > 4) {
            val stem = base.dropLast(2)
            result.add(stem)
            result.add(stem + "e")
            if (stem.endsWith("l")) result.add(stem + "e")
        }

        return result.toList()
    }
}
