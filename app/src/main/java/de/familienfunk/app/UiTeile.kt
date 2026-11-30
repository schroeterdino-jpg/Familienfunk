package de.familienfunk.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.PowerManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------------- Farben ----------------

val Grund = Color(0xFF121417)
val Flaeche = Color(0xFF1E2126)
val FlaecheHell = Color(0xFF2A2E35)
val Orange = Color(0xFFFF8A1F)
val OrangeDunkel = Color(0xFF2A1F14)
val Gruen = Color(0xFF3DDC84)
val Grau = Color(0xFFA9AEB5)
val Weiss = Color(0xFFF2F2F0)
val Rot = Color(0xFFE5484D)
val Gelb = Color(0xFFFFC531)
val Pink = Color(0xFFFF8CC6)

val PersonenFarben = listOf(
    Color(0xFF2F6FED), Color(0xFFD94B8C), Color(0xFF8A5CF6), Color(0xFF20A67A),
    Color(0xFFE5484D), Color(0xFFE0A100), Color(0xFF0EA5E9), Color(0xFF9C6B3C),
)

fun farbe(i: Int) = PersonenFarben[((i % PersonenFarben.size) + PersonenFarben.size) % PersonenFarben.size]

// ---------------- Listen ----------------

val LAUNEN = listOf(
    "☕ Kaffee", "😴 Schläft", "🍳 Kocht", "📺 Couch", "🚗 Unterwegs",
    "💼 Arbeit", "🛁 Bad", "🎮 Zockt", "🏡 Garten", "🤒 Krank",
)

fun launeEmoji(l: String) = l.substringBefore(" ")
fun launeText(l: String) = l.substringAfter(" ", "")

val RIESEN_EMOJIS = listOf(
    "😂", "🤣", "😍", "🥰", "😘", "😎", "🤩", "🥳", "😜", "🤪", "😇", "🙃",
    "😱", "😳", "🥺", "😭", "😡", "🤯", "🥶", "🥵", "😴", "🤢", "🤮", "🤠",
    "👍", "👎", "👏", "🙌", "💪", "🙏", "👋", "✌️", "🤞", "🖕", "👀", "💋",
    "❤️", "💔", "💖", "🔥", "✨", "⭐", "💯", "💥", "💩", "👻", "💀", "🤖",
    "🎉", "🎂", "🎁", "🍕", "🍔", "🍺", "☕", "🍦", "🐶", "🐱", "🦄", "🐷",
    "🌈", "☀️", "🌧", "⚽", "🏆", "🚗", "🏠", "💤",
)

val ANIMATIONEN = listOf("wackeln", "drehen", "explodieren", "huepfen")

data class RegenSorte(val schluessel: String, val name: String, val zeichen: List<String>)

val REGEN = listOf(
    RegenSorte("herzen", "Herzen", listOf("❤️", "💖", "💕", "💘")),
    RegenSorte("konfetti", "Konfetti", listOf("🎉", "🎊", "✨", "🥳")),
    RegenSorte("sterne", "Sterne", listOf("⭐", "🌟", "✨")),
    RegenSorte("geld", "Geld", listOf("💸", "💰", "🤑", "💶")),
    RegenSorte("kacka", "Kacka", listOf("💩")),
    RegenSorte("schnee", "Schnee", listOf("❄️", "☃️", "❄️")),
)

val REAKTIONEN = listOf("❤️", "👍", "😂", "😮", "😢", "🔥")

// ---------------- Allgemeines ----------------

@Composable
fun Thema(inhalt: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Orange, onPrimary = Grund, background = Grund, surface = Grund,
            onBackground = Weiss, onSurface = Weiss,
        ),
    ) {
        Surface(Modifier.fillMaxSize(), color = Grund) { inhalt() }
    }
}

/** Zählt regelmäßig hoch, damit „zuhause“ und „tippt“ aktuell bleiben */
@Composable
fun takt(ms: Long = 3000): Int {
    var t by remember { mutableIntStateOf(0) }
    LaunchedEffect(ms) { while (true) { delay(ms); t++ } }
    return t
}

/** Rundes Bild einer Person: Profilfoto, sonst Anfangsbuchstabe. Mit grünem Punkt und Laune. */
@Composable
fun Kreis(
    name: String,
    farbIndex: Int,
    groesse: Int = 52,
    daheim: Boolean? = null,
    gedimmt: Boolean = false,
    id: String? = null,
    laune: String = "",
) {
    val meinStand by Zentrale.meinBild.collectAsState()
    val bilder by Zentrale.bilder.collectAsState()
    val stand = when (id) {
        null -> 0L
        Zentrale.meineId -> meinStand
        else -> bilder[id] ?: 0L
    }
    val foto by produceState<ImageBitmap?>(null, id, stand) {
        value = if (id == null || stand == 0L) null else withContext(Dispatchers.IO) {
            val f = Zentrale.bildDatei(id)
            if (f.exists()) ladeBitmap(f.absolutePath, 300)?.asImageBitmap() else null
        }
    }
    Box(Modifier.size(groesse.dp)) {
        val b = foto
        if (b != null) {
            Image(
                b, contentDescription = name, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(CircleShape),
                alpha = if (gedimmt) 0.45f else 1f,
            )
        } else {
            Box(
                Modifier.fillMaxSize().clip(CircleShape)
                    .background(if (gedimmt) FlaecheHell else farbe(farbIndex)),
                contentAlignment = Alignment.Center,
            ) {
                Text(name.take(1).uppercase(), color = Weiss, fontWeight = FontWeight.Bold, fontSize = (groesse * 0.38).sp)
            }
        }
        if (daheim == true) {
            Box(
                Modifier.size((groesse * 0.27).dp).align(Alignment.BottomEnd).clip(CircleShape)
                    .background(Grund).padding(2.dp).clip(CircleShape).background(Gruen),
            )
        }
        if (laune.isNotBlank()) {
            Text(
                launeEmoji(laune), fontSize = (groesse * 0.32).sp,
                modifier = Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp),
            )
        }
    }
}

@Composable
fun KnopfRund(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    hell: Boolean = false,
    hintergrund: Color? = null,
    schrift: Color? = null,
) {
    Box(
        modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp))
            .background(hintergrund ?: if (hell) Orange else Flaeche).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = schrift ?: if (hell) Grund else Weiss, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

fun imWlan(c: Context): Boolean {
    val cm = c.getSystemService(ConnectivityManager::class.java)
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
    return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
}

fun akkuFrei(c: Context): Boolean =
    c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)

fun uhrzeit(t: Long): String {
    val tag = SimpleDateFormat("ddMMyy", Locale.GERMAN)
    return if (tag.format(Date(t)) == tag.format(Date()))
        SimpleDateFormat("HH:mm", Locale.GERMAN).format(Date(t))
    else SimpleDateFormat("dd.MM.", Locale.GERMAN).format(Date(t))
}

fun vorschau(n: Nachricht): String {
    if (n.art == "info") return n.text
    val wer = if (n.meine) "Du: " else if (n.chat == FAMILIE) "${n.vonName}: " else ""
    return wer + when (n.art) {
        "foto" -> "Foto"
        "emoji" -> "Riesen-Emoji ${n.text.substringBefore("|")}"
        "stups" -> "Anstupser"
        "sprache" -> "Sprachnachricht · ${stimmeName(n.text)}"
        else -> n.text
    }
}

@Composable
fun Bild(pfad: String, max: Int, modifier: Modifier) {
    val bild by produceState<ImageBitmap?>(null, pfad) {
        value = withContext(Dispatchers.IO) { ladeBitmap(pfad, max)?.asImageBitmap() }
    }
    val b = bild
    if (b == null) Box(modifier.size(200.dp, 150.dp).background(Flaeche))
    else Image(b, contentDescription = "Foto", modifier = modifier, contentScale = ContentScale.Fit)
}
