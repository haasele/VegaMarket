package de.prospektkompass.shared

/**
 * Regelbasierte Einstufung von Prospekt-Angeboten.
 *
 * Grundsatz: lieber "unklar" oder "tierisch" als fälschlich "vegan". Aus einem Prospekttitel allein
 * ist keine 100 %-Aussage möglich, deshalb liefert jede Einstufung eine Sicherheit (confidence) und
 * eine Begründung. Genauere Daten (EAN -> Zutatenliste, z. B. Open Food Facts) sind der nächste Schritt.
 *
 * Reihenfolge der Prüfungen (erste Treffer gewinnt):
 *  0 Non-Food  1 Normalisierung  2 "vegan"-Kennzeichnung  3 "vegetarisch"-Kennzeichnung
 *  4 pflanzliche Alternative  5 pflanzliches Eiweiß + Fleischname  6 tierische Begriffe
 *  7 Lab-Käse  8 Milch/Ei/Honig  9 Verarbeitetes/Süßes (unklar)  10 pflanzliche Rohware  11 unklar
 */
object DietClassifier {

    fun classify(
        title: String,
        description: String? = null,
        brand: String? = null,
        categoryHint: String? = null,
    ): Classification {
        val rawTokens = tokenize(listOfNotNull(brand, title, description).joinToString(" "))
        val rawText = rawTokens.joinToString(" ")

        // 0 Non-Food
        val cat = categoryHint?.let { tokenize(it).joinToString(" ") }
        if (cat != null && NON_FOOD_CATEGORIES.any { it in cat }) {
            return Classification(Diet.NON_FOOD, 0.9, "Kategorie „$categoryHint“ ist kein Lebensmittel")
        }
        NON_FOOD.firstHit(rawTokens, rawText)?.let {
            return Classification(Diet.NON_FOOD, 0.85, "Kein Lebensmittel („${it.s}“)")
        }

        // 1 Normalisierung: Fehltreffer-Wörter entschärfen, Pflanzendrinks erkennbar machen
        var text = rawText
        for ((from, to) in REPLACEMENTS) text = text.replace(from, to)
        val tokens = text.split(' ').filter { it.isNotEmpty() }

        // 2 explizit vegan
        val negated = NEGATED_VEGAN.any { it in text }
        if (!negated) VEGAN_MARKERS.firstHit(tokens, text)?.let {
            return Classification(Diet.VEGAN, 0.95, "Als vegan/pflanzlich gekennzeichnet („${it.s}“)")
        }

        // 3 explizit vegetarisch
        VEGETARIAN_SUBSTITUTES.firstHit(tokens, text)?.let {
            return Classification(Diet.VEGETARIAN, 0.8, "Fleisch-/Wurstersatz („${it.s}“), vegan nicht bestätigt")
        }
        VEGETARIAN_MARKERS.firstHit(tokens, text)?.let {
            val conf = if (it.s == "veggie") 0.75 else 0.9
            return Classification(Diet.VEGETARIAN, conf, "Als vegetarisch gekennzeichnet („${it.s}“), vegan nicht bestätigt")
        }

        // 4 pflanzliche Alternative (Käsealternative, Joghurtalternative, ...)
        PLANT_ALTERNATIVE.firstHit(tokens, text)?.let {
            return Classification(Diet.VEGAN, 0.8, "Pflanzliche Alternative („${it.s}“)")
        }

        // 5 pflanzliches Eiweiß mit Fleischname (z. B. Tofu-Bratwurst)
        val animal = ANIMAL.firstHit(tokens, text)
        if (animal != null) {
            PLANT_PROTEIN.firstHit(tokens, text)?.let {
                return Classification(Diet.VEGETARIAN, 0.85, "Pflanzliche Basis („${it.s}“) mit Fleischname, vegan nicht bestätigt")
            }
            // 6 tierische Begriffe
            val conf = if (animal.s in WEAK_ANIMAL) 0.75 else 0.95
            return Classification(Diet.ANIMAL, conf, "Enthält tierischen Begriff („${animal.s}“)")
        }

        // 7 Lab-Käse (traditionell mit tierischem Lab)
        LAB_CHEESE.firstHit(tokens, text)?.let {
            return Classification(Diet.VEGETARIAN, 0.6, "Hartkäse („${it.s}“): traditionell mit tierischem Lab")
        }

        // 8 Milch, Ei, Honig, ...
        VEGETARIAN_TERMS.firstHit(tokens, text)?.let {
            return Classification(Diet.VEGETARIAN, 0.9, "Enthält Milch-/Ei-/Honig-Begriff („${it.s}“)")
        }

        // 9 verarbeitet / süß: Zutaten unbekannt
        PROCESSED.firstHit(tokens, text)?.let {
            return Classification(Diet.UNKNOWN, 0.5, "Verarbeitetes Produkt („${it.s}“): Zutaten nötig")
        }

        // 10 pflanzliche Rohware
        PLANT.firstHit(tokens, text)?.let {
            return Classification(Diet.VEGAN, 0.9, "Pflanzliches Produkt („${it.s}“)")
        }
        LIKELY_PLANT.firstHit(tokens, text)?.let {
            return Classification(Diet.VEGAN, 0.7, "Meist vegan („${it.s}“), Zutatenliste prüfen")
        }

        // 11 unklar
        return Classification(Diet.UNKNOWN, 0.3, "Keine eindeutigen Hinweise im Angebotstext")
    }

    // ---------------------------------------------------------------- Textaufbereitung

    internal fun tokenize(s: String): List<String> {
        val sb = StringBuilder()
        for (ch in s.lowercase()) {
            when (ch) {
                'ä' -> sb.append("ae")
                'ö' -> sb.append("oe")
                'ü' -> sb.append("ue")
                'ß' -> sb.append("ss")
                'é', 'è', 'ê' -> sb.append('e')
                else -> if (ch.isLetterOrDigit()) sb.append(ch) else sb.append(' ')
            }
        }
        return sb.toString().split(' ').filter { it.isNotEmpty() }
    }

    private fun n(s: String) = tokenize(s).joinToString(" ")

    // ---------------------------------------------------------------- Begriffs-Matching

    private enum class M { SUB, PRE, END, WORD, EXACT }

    private class Term(val s: String, val m: M) {
        fun hit(tokens: List<String>, text: String): Boolean = when (m) {
            M.SUB -> text.contains(s)
            M.PRE -> tokens.any { it.startsWith(s) || it.endsWith(s) }
            M.END -> tokens.any { it.endsWith(s) }
            M.WORD -> tokens.any { t -> WORD_SUFFIXES.any { t == s + it } }
            M.EXACT -> tokens.any { it == s }
        }
    }

    private val WORD_SUFFIXES = listOf("", "e", "n", "en", "s", "er")

    private fun List<Term>.firstHit(tokens: List<String>, text: String): Term? = firstOrNull { it.hit(tokens, text) }

    private fun sub(vararg s: String) = s.map { Term(n(it), M.SUB) }
    private fun pre(vararg s: String) = s.map { Term(n(it), M.PRE) }
    private fun end(vararg s: String) = s.map { Term(n(it), M.END) }
    private fun word(vararg s: String) = s.map { Term(n(it), M.WORD) }
    private fun exact(vararg s: String) = s.map { Term(n(it), M.EXACT) }

    // ---------------------------------------------------------------- Lexikon

    private val NON_FOOD_CATEGORIES = listOf(
        "non food", "haushalt", "drogerie", "kosmetik", "tierbedarf", "heimtier", "garten", "werkzeug",
        "elektro", "bekleidung", "textil", "spielzeug", "baumarkt", "kfz",
    ).map(::n)

    private val NON_FOOD: List<Term> =
        sub(
            "waschmittel", "spuelmittel", "spuelmaschine", "weichspueler", "shampoo", "duschgel", "zahnpasta",
            "zahnbuerste", "parfum", "rasier", "windel", "toilettenpapier", "kuechenrolle", "taschentuch",
            "feuchttuecher", "sonnenmilch", "koerpermilch", "reinigungsmilch", "gesichtsmilch", "handcreme",
            "gesichtscreme", "tagescreme", "nachtcreme", "sonnencreme", "lotion", "futter", "katzen", "hunde",
            "tiernahrung", "bohrmaschine", "akkuschrauber", "werkzeug", "batterie", "akku", "lampe", "leuchte",
            "kerze", "staubsauger", "laptop", "fernseher", "smartphone", "kopfhoerer", "kissen", "bettwaesche",
            "handtuch", "socken", "strumpf", "jacke", "pullover", "rucksack", "koffer", "spielzeug", "fahrrad",
            "gartenschlauch", "rasenmaeher", "blumenerde", "duenger", "fleischwolf", "fleischklopfer",
            "grillzange", "grillrost", "gasgrill", "holzkohlegrill", "kochtopf", "besteck", "geschirr",
        ) + word("kabel", "decke", "hose", "tasse") + sub("grillkohle")

    /** Wörter, die nach "milch"/"butter"/... pflanzlich sind, bzw. Fehltreffer verursachen. */
    private val REPLACEMENTS: List<Pair<String, String>> = buildList {
        for (p in listOf("hafer", "soja", "mandel", "reis", "kokos", "nuss", "cashew", "erbsen", "dinkel", "hanf", "haselnuss")) {
            add("${p}milch" to "${p}drink")
            add("$p milch" to "${p}drink")
            add("$p drink" to "${p}drink")
        }
        add("fleischtomate" to "tomate")
        add("ochsenherz" to "tomate")
        add("kakaobutter" to "kakaofett")
        add("kakao butter" to "kakaofett")
        add("erdnussbutter" to "erdnussmus")
        add("erdnuss butter" to "erdnussmus")
        add("mandelbutter" to "mandelmus")
        add("nussbutter" to "nussmus")
        add("sheabutter" to "shea")
        add("wassereis" to "sorbet")
        add("kaugummi" to "kaugum")
        for (s in listOf("kopf", "feld", "eisberg", "romana", "roemer", "blatt", "pflueck")) add("${s}salat" to "salatgruen")
    }

    private val NEGATED_VEGAN = listOf("nicht vegan", "nicht fuer veganer", "kein vegan")

    private val VEGAN_MARKERS = sub(
        "vegan", "pflanzlich", "plant based", "plantbased", "vemondo", "veganz", "simply v", "violife",
        "oatly", "alpro", "like meat", "beyond meat",
    ) + exact("planted")

    private val VEGETARIAN_SUBSTITUTES = sub("fleischersatz", "fleischalternative", "wurstersatz", "wurstalternative")

    private val VEGETARIAN_MARKERS = sub("vegetarisch", "vegetarier", "fleischlos", "fleischfrei", "ohne fleisch", "veggie")

    private val PLANT_ALTERNATIVE = sub("alternative", "ersatz")

    private val PLANT_PROTEIN = sub("tofu", "seitan", "tempeh", "soja", "jackfruit", "lupine", "erbsenprotein", "pflanzenprotein")

    /** Begriffe, die nur mit Abschlag gelten (Gelatine in Gummibärchen & Co. ist typisch, aber nicht sicher). */
    private val WEAK_ANIMAL = setOf("gummibaer", "fruchtgummi", "weingummi", "gummibonbon", "marshmallow", "haribo", "sushi")

    private val ANIMAL: List<Term> =
        sub(
            "fleisch", "wurst", "wuerst", "schinken", "speck", "salami", "schnitzel", "steak", "haehn", "huhn",
            "huehn", "truthahn", "kotelett", "gulasch", "frikadelle", "bulette", "boulette", "gyros", "doener",
            "kebab", "nugget", "chicken", "bacon", "kassler", "mortadella", "chorizo", "prosciutto", "bresaola",
            "pastrami", "lyoner", "leberkaes", "fisch", "lachs", "thunfisch", "hering", "forelle", "kabeljau",
            "scholle", "garnele", "shrimp", "krabbe", "muschel", "tintenfisch", "calamari", "kaviar", "sardine",
            "makrele", "pangasius", "dorade", "zander", "matjes", "surimi", "meeresfruecht", "gelatine",
            "schmalz", "innerei", "knochen", "ochsen", "kaninchen", "hummer", "austern", "eisbein", "haxe",
            "rippchen", "spareribs", "tatar", "carpaccio", "aufschnitt", "hackepeter", "aspik",
            "gummibaer", "fruchtgummi", "weingummi", "gummibonbon", "marshmallow", "haribo", "sushi",
        ) + pre("rind", "schwein", "kalb", "lamm", "leber", "mett", "pute", "hack", "gans", "gaense") +
            word("ente", "enten", "entenbrust", "entenkeule", "aal", "reh", "wildschwein")

    private val LAB_CHEESE = sub("parmesan", "parmigiano", "grana padano", "pecorino")

    private val VEGETARIAN_TERMS: List<Term> =
        sub(
            "milch", "kaese", "joghurt", "jogurt", "quark", "sahne", "butter", "schmand", "kefir", "skyr",
            "mozzarella", "gouda", "edamer", "emmentaler", "tilsiter", "cheddar", "feta", "camembert", "brie",
            "mascarpone", "ricotta", "gorgonzola", "molke", "honig", "mayonnaise", "mayo", "remoulade", "milka",
            "nutella", "speiseeis", "eiscreme", "creme fraiche",
        ) + pre("eier") + exact("ei", "eis")

    private val PROCESSED = sub(
        "kuchen", "torte", "strudel", "keks", "gebaeck", "croissant", "schokolade", "schoko", "praline", "bonbon",
        "riegel", "dessert", "pudding", "creme", "waffel", "muffin", "donut", "berliner", "stollen", "lebkuchen",
        "spekulatius", "plaetzchen", "brot", "broetchen", "toast", "pizza", "burger", "lasagne", "suppe",
        "sauce", "dressing", "aufstrich", "fertiggericht", "gericht", "snack", "chips", "muesli", "cereal",
        "bruehe", "likoer", "gummi",
    ) + end("salat", "wein", "bier") + word("sekt", "wein", "bier")

    private val PLANT: List<Term> =
        word(
            "apfel", "banane", "tomate", "gurke", "paprika", "kartoffel", "zwiebel", "knoblauch", "karotte",
            "moehre", "erdbeere", "heidelbeere", "himbeere", "brombeere", "kirsche", "traube", "orange", "zitrone",
            "limette", "mandarine", "clementine", "kiwi", "mango", "ananas", "melone", "birne", "pflaume",
            "pfirsich", "nektarine", "avocado", "brokkoli", "blumenkohl", "spinat", "zucchini", "aubergine",
            "kohl", "champignon", "pilz", "spargel", "bohne", "linse", "kichererbse", "rucola", "lauch", "porree",
            "sellerie", "radieschen", "rettich", "kuerbis", "mais", "nuss", "walnuss", "cashew", "haselnuss",
            "erdnuss", "nuesse", "walnuesse", "haselnuesse", "erdnuesse", "mandel", "pistazie", "rosine", "dattel", "feige", "reis", "haferflocken", "mehl", "zucker",
            "salz", "kaffee", "tee", "wasser", "mineralwasser", "limonade", "cola", "senf", "ketchup", "essig",
            "hummus", "falafel", "tofu", "tempeh", "seitan",
        ) + sub(
            "salatgruen", "salatgurke", "traube", "olivenoel", "rapsoel", "sonnenblumenoel", "kokosoel", "haferdrink",
            "sojadrink", "mandeldrink", "reisdrink", "kokosdrink", "nussdrink", "erbsendrink", "cashewdrink",
            "dinkeldrink", "hanfdrink", "haselnussdrink", "pflanzendrink", "saft", "sorbet", "basmati",
            "jasmin reis", "vollkornreis", "erdnussmus", "mandelmus", "nussmus", "tofu", "tempeh", "seitan",
        )

    private val LIKELY_PLANT = sub("nudel", "spaghetti", "pasta", "margarine", "marmelade", "konfituere")
}
