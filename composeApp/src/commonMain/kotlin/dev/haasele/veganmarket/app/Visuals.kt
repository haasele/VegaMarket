package dev.haasele.veganmarket.app

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import com.composables.icons.lucide.*
import dev.haasele.veganmarket.shared.Diet
import dev.haasele.veganmarket.shared.Offer

/** Vom Admin hochgeladene Bilder liegen auf dem eigenen Server und kommen als relative Adresse ("/media/…"). */
fun absoluteImageUrl(u: String): String = if (u.startsWith("/")) apiBaseUrl().trimEnd('/') + u else u

/** Passendes Lucide-Motiv zu einem Angebot (Prospekte liefern keine freien Produktfotos, daher illustrativ). */
fun offerIcon(o: Offer): ImageVector {
    val t = (o.title + " " + (o.category ?: "")).lowercase()
    fun has(vararg k: String) = k.any { it in t }
    return when {
        has("katzen", "hunde", "tierfutter") -> Lucide.PawPrint
        has("akkuschrauber", "werkzeug", "schrauber") -> Lucide.Wrench
        has("wasch", "reiniger", "spül") -> Lucide.SprayCan
        has("banane") -> Lucide.Banana
        has("apfel", "äpfel") -> Lucide.Apple
        has("kirsch", "erdbeer", "beere") -> Lucide.Cherry
        has("zitrone", "orange", "mandarine") -> Lucide.Citrus
        has("tomate", "salat", "gurke", "paprika") -> Lucide.Salad
        has("möhre", "karotte") -> Lucide.Carrot
        has("lachs", "fisch", "thunfisch") -> Lucide.Fish
        has("hähnchen", "huhn", "geflügel") -> Lucide.Drumstick
        has("rind", "hack", "steak") -> Lucide.Beef
        has("wurst", "würstchen", "schinken", "salami", "bratwurst") -> Lucide.Ham
        has("ei ", "eier") -> Lucide.EggFried
        has("pizza") -> Lucide.Pizza
        has("nudel", "spaghetti", "reis", "mehl", "brot", "müsli") -> Lucide.Wheat
        has("kichererbse", "bohne", "linse", "tofu") -> Lucide.Bean
        has("erdnuss", "nuss", "mandel") -> Lucide.Nut
        has("eis ", "wassereis") -> Lucide.IceCreamCone
        has("haribo", "gummi", "schoko", "bonbon") -> Lucide.Candy
        has("keks", "cookie") -> Lucide.Cookie
        has("kaffee", "tee") -> Lucide.Coffee
        has("saft", "limo", "cola", "wasser") -> Lucide.CupSoda
        has("wein", "sekt") -> Lucide.Wine
        has("bier") -> Lucide.Beer
        has("milch", "skyr", "joghurt", "käse", "gouda", "parmesan", "quark", "butter", "sahne", "drink") -> Lucide.Milk
        has("hafer") -> Lucide.Wheat
        else -> when (o.diet) {
            Diet.NON_FOOD -> Lucide.Package
            Diet.ANIMAL -> Lucide.Drumstick
            Diet.VEGAN, Diet.VEGETARIAN -> Lucide.Sprout
            Diet.UNKNOWN -> Lucide.ShoppingBasket
        }
    }
}

fun dietIcon(d: Diet): ImageVector = when (d) {
    Diet.VEGAN -> Lucide.Leaf
    Diet.VEGETARIAN -> Lucide.Sprout
    Diet.ANIMAL -> Lucide.Drumstick
    Diet.UNKNOWN -> Lucide.CircleQuestionMark
    Diet.NON_FOOD -> Lucide.Package
}

/**
 * Multipliziert das Bild mit dem Hintergrund: das Weiß der Produktfotos nimmt die Farbe des Untergrunds an, es entsteht kein
 * weißer Kasten mehr, sondern ein fließender Übergang. (Im Dunkelmodus nicht sinnvoll – dort bleibt das Foto unverändert.)
 */
fun Modifier.blendMultiply(enabled: Boolean = true): Modifier = if (!enabled) this else this.drawWithContent {
    val paint = Paint().apply { blendMode = BlendMode.Multiply }
    drawIntoCanvas { c ->
        c.saveLayer(Rect(0f, 0f, size.width, size.height), paint)
        drawContent()
        c.restore()
    }
}
