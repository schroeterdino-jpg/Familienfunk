package de.familienfunk.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------------- Farben ----------------

val Grund = Color(0xFF121417)
val Flaeche = Color(0xFF1E2126)
val FlaecheHell = Color(0xFF2A2E35)
val Orange = Color(0xFFFF8A1F)
val Gruen = Color(0xFF3DDC84)
val Grau = Color(0xFFA9AEB5)
val Weiss = Color(0xFFF2F2F0)
val Rot = Color(0xFFE5484D)

val PersonenFarben = listOf(
    Color(0xFF2F6FED), Color(0xFFD94B8C), Color(0xFF8A5CF6), Color(0xFF20A67A),
    Color(0xFFE5484D), Color(0xFFE0A100), Color(0xFF0EA5E9), Color(0xFF9C6B3C),
)

fun farbe(i: Int) = PersonenFarben[((i % PersonenFarben.size) + PersonenFarben.size) % PersonenFarben.size]

val Emojis = listOf("😂", "❤️", "👍", "🎉", "😱", "🥳", "🍕", "😴", "🔥", "👋", "😘", "🙈")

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

/** Läuft alle 3 Sekunden weiter, damit „zuhause“ aktuell bleibt */
@Composable
fun takt(): Int {
    val t by produceState(0) { while (true) { delay(3000); value++ } }
    return t
}

// ---------------- Gerüst ----------------

@Composable
fun FunkApp(ziel: MutableState<String?>) {
    val ctx = LocalContext.current
    val name by Zentrale.meinName.collectAsState()
    var seite by remember { mutableStateOf("start") }

    if (name.isBlank() || seite == "profil") {
        Einrichtung(
            abbrechen = if (name.isBlank()) null else ({ seite = "start" }),
        ) { n, f ->
            Zentrale.speichereProfil(n, f)
            FunkService.starte(ctx)
            seite = "start"
        }
        return
    }

    val rechte = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        FunkService.starte(ctx)
    }
    LaunchedEffect(Unit) {
        val fehlt = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }
        if (fehlt.isNotEmpty()) rechte.launch(fehlt.toTypedArray())
    }
    LaunchedEffect(ziel.value) {
        ziel.value?.let { seite = "chat:$it"; ziel.value = null }
    }

    Box(Modifier.fillMaxSize()) {
        when {
            seite.startsWith("chat:") -> ChatBildschirm(
                chat = seite.removePrefix("chat:"),
                zurueck = { seite = "start" },
                funken = { seite = "funk" },
            )
            seite == "funk" -> FunkBildschirm(zurueck = { seite = "start" })
            else -> StartBildschirm(
                oeffne = { seite = "chat:$it" },
                funken = { seite = "funk" },
                profil = { seite = "profil" },
            )
        }
        EffektSchicht()
    }
}

// ---------------- Bausteine ----------------

@Composable
fun Kreis(name: String, farbIndex: Int, groesse: Int = 52, daheim: Boolean? = null, gedimmt: Boolean = false) {
    Box(Modifier.size(groesse.dp)) {
        Box(
            Modifier.fillMaxSize().clip(CircleShape)
                .background(if (gedimmt) FlaecheHell else farbe(farbIndex)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                name.take(1).uppercase(), color = Weiss, fontWeight = FontWeight.Bold,
                fontSize = (groesse * 0.38).sp,
            )
        }
        if (daheim == true) {
            Box(
                Modifier.size((groesse * 0.27).dp).align(Alignment.BottomEnd).clip(CircleShape)
                    .background(Grund).padding(2.dp).clip(CircleShape).background(Gruen),
            )
        }
    }
}

@Composable
fun KnopfRund(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, hell: Boolean = false) {
    Box(
        modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp))
            .background(if (hell) Orange else Flaeche).clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (hell) Grund else Weiss, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
    }
}

fun imWlan(c: Context): Boolean {
    val cm = c.getSystemService(ConnectivityManager::class.java)
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
    return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
}

fun akkuFrei(c: Context): Boolean =
    c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)

// ---------------- Start ----------------

@Composable
fun StartBildschirm(oeffne: (String) -> Unit, funken: () -> Unit, profil: () -> Unit) {
    val ctx = LocalContext.current
    val tick = takt()
    val personen by Zentrale.personen.collectAsState()
    val chats by Zentrale.chats.collectAsState()
    val ungelesen by Zentrale.ungelesen.collectAsState()
    val name by Zentrale.meinName.collectAsState()
    val wlan = remember(tick) { imWlan(ctx) }
    val akkuOk = remember(tick) { akkuFrei(ctx) }
    val jetzt = remember(tick) { System.currentTimeMillis() }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Familienfunk", fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Box(Modifier.clip(CircleShape).clickable(onClick = profil)) {
                Kreis(name, Zentrale.meineFarbe, 44)
            }
        }
        Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (wlan) Gruen else Rot))
            Spacer(Modifier.width(8.dp))
            Text(
                if (wlan) "Im WLAN · ohne Internet" else "Kein WLAN – Funk und Chat warten",
                color = Grau, fontSize = 14.sp,
            )
        }

        if (!akkuOk) {
            Column(
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp)).background(Color(0xFF2A1F14)).padding(14.dp),
            ) {
                Text("Wichtig fürs gesperrte Handy", fontWeight = FontWeight.Bold, color = Orange)
                Text(
                    "Damit Funk und Nachrichten auch bei gesperrtem Bildschirm ankommen, darf das Handy die App nicht schlafen legen.",
                    color = Weiss, fontSize = 14.sp,
                )
                Spacer(Modifier.height(8.dp))
                KnopfRund("Jetzt erlauben", hell = true, onClick = {
                    try {
                        ctx.startActivity(
                            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                                .setData(Uri.parse("package:${ctx.packageName}")),
                        )
                    } catch (_: Exception) {
                        ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                })
            }
        }

        Text(
            "WER IST ZUHAUSE?", color = Grau, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 10.dp),
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Kreis(name, Zentrale.meineFarbe, 56, daheim = wlan)
                Text("Ich", fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            }
            personen.values.sortedBy { it.name }.forEach { p ->
                val da = p.daheim(jetzt)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clickable { oeffne(p.id) },
                ) {
                    Kreis(p.name, p.farbe, 56, daheim = da, gedimmt = !da)
                    Text(
                        if (da) p.name else "${p.name} · weg", fontSize = 13.sp,
                        color = if (da) Weiss else Grau, modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        if (personen.isEmpty()) {
            Text(
                "Noch niemand gefunden. Installiere Familienfunk auf einem zweiten Handy im selben WLAN – die Handys finden sich von selbst.",
                color = Grau, fontSize = 14.sp, modifier = Modifier.padding(20.dp),
            )
        }

        Spacer(Modifier.height(12.dp))
        val eintraege = buildList {
            add(FAMILIE)
            addAll(personen.keys.sortedByDescending { chats[it]?.lastOrNull()?.zeit ?: 0L })
        }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            items(eintraege) { chat ->
                val letzte = chats[chat]?.lastOrNull()
                val p = personen[chat]
                val zahl = ungelesen[chat] ?: 0
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(if (zahl > 0) Flaeche else Color.Transparent)
                        .clickable { oeffne(chat) }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (chat == FAMILIE) {
                        Box(
                            Modifier.size(52.dp).clip(CircleShape).background(Orange),
                            contentAlignment = Alignment.Center,
                        ) { Text("⌂", color = Grund, fontSize = 28.sp, fontWeight = FontWeight.Bold) }
                    } else {
                        Kreis(p?.name ?: "?", p?.farbe ?: 0, 52)
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(
                            if (chat == FAMILIE) "Familie" else p?.name ?: "?",
                            fontWeight = FontWeight.Bold, fontSize = 16.sp,
                        )
                        Text(
                            letzte?.let { vorschau(it) } ?: "Noch keine Nachrichten",
                            color = Grau, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        if (letzte != null) Text(uhrzeit(letzte.zeit), color = if (zahl > 0) Orange else Grau, fontSize = 12.sp)
                        if (zahl > 0) {
                            Box(
                                Modifier.padding(top = 4.dp).size(22.dp).clip(CircleShape).background(Orange),
                                contentAlignment = Alignment.Center,
                            ) { Text("$zahl", color = Grund, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
        }

        Box(
            Modifier.padding(16.dp).fillMaxWidth().height(64.dp).clip(RoundedCornerShape(32.dp))
                .background(Orange).clickable(onClick = funken),
            contentAlignment = Alignment.Center,
        ) {
            Text("Funken", color = Grund, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}

fun uhrzeit(t: Long): String {
    val heute = SimpleDateFormat("ddMMyy", Locale.GERMAN)
    return if (heute.format(Date(t)) == heute.format(Date()))
        SimpleDateFormat("HH:mm", Locale.GERMAN).format(Date(t))
    else SimpleDateFormat("dd.MM.", Locale.GERMAN).format(Date(t))
}

fun vorschau(n: Nachricht): String {
    val wer = if (n.meine) "Du: " else if (n.chat == FAMILIE) "${n.vonName}: " else ""
    return wer + when (n.art) {
        "foto" -> "Foto"
        "emoji" -> "Riesen-Emoji ${n.text}"
        "stups" -> "Anstupser"
        else -> n.text
    }
}

// ---------------- Chat ----------------

@Composable
fun ChatBildschirm(chat: String, zurueck: () -> Unit, funken: () -> Unit) {
    val ctx = LocalContext.current
    BackHandler(onBack = zurueck)
    val chats by Zentrale.chats.collectAsState()
    val personen by Zentrale.personen.collectAsState()
    val nachrichten = chats[chat] ?: emptyList()
    val p = personen[chat]
    val tick = takt()
    val jetzt = remember(tick) { System.currentTimeMillis() }

    DisposableEffect(chat) {
        Zentrale.offenerChat = chat
        Zentrale.gelesen(chat)
        onDispose { if (Zentrale.offenerChat == chat) Zentrale.offenerChat = null }
    }
    LaunchedEffect(nachrichten.size) { Zentrale.gelesen(chat) }

    var text by remember { mutableStateOf("") }
    var emojiAuswahl by remember { mutableStateOf(false) }
    var grossesBild by remember { mutableStateOf<String?>(null) }
    var fotoDatei by remember { mutableStateOf<File?>(null) }

    val kamera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = fotoDatei
        if (ok && f != null && f.length() > 0) Zentrale.sendeFoto(chat, f)
    }
    val galerie = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val f = File(File(ctx.cacheDir, "kamera").apply { mkdirs() }, "galerie_${System.currentTimeMillis()}.jpg")
            ctx.contentResolver.openInputStream(uri)?.use { ein -> f.outputStream().use { ein.copyTo(it) } }
            Zentrale.sendeFoto(chat, f)
        }
    }

    val liste = rememberLazyListState()
    LaunchedEffect(nachrichten.size) {
        if (nachrichten.isNotEmpty()) liste.animateScrollToItem(nachrichten.size - 1)
    }

    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable(onClick = zurueck),
                contentAlignment = Alignment.Center,
            ) { Text("‹", fontSize = 34.sp, color = Weiss) }
            if (chat == FAMILIE) {
                Box(Modifier.size(42.dp).clip(CircleShape).background(Orange), contentAlignment = Alignment.Center) {
                    Text("⌂", color = Grund, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
            } else Kreis(p?.name ?: "?", p?.farbe ?: 0, 42)
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(if (chat == FAMILIE) "Familie" else p?.name ?: "?", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                val status = if (chat == FAMILIE) "${personen.values.count { it.daheim(jetzt) } + 1} zuhause"
                else if (p?.daheim(jetzt) == true) "zuhause" else "nicht im WLAN – Nachrichten warten"
                Text(status, color = if (status.contains("warten")) Grau else Gruen, fontSize = 12.sp)
            }
            KnopfRund("Funk", onClick = funken, hell = true)
        }
        HorizontalDivider(color = Flaeche)

        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
            state = liste,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
        ) {
            items(nachrichten, key = { it.id }) { n ->
                Blase(n, zeigeName = chat == FAMILIE, oeffneBild = { grossesBild = it })
            }
        }

        if (emojiAuswahl) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
            ) {
                Emojis.forEach { e ->
                    Box(
                        Modifier.size(52.dp).clip(CircleShape).clickable {
                            Zentrale.sendeEffekt(chat, "emoji", e); emojiAuswahl = false
                        },
                        contentAlignment = Alignment.Center,
                    ) { Text(e, fontSize = 30.sp) }
                }
            }
        }
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KnopfRund("Anstupsen", onClick = { Zentrale.sendeEffekt(chat, "stups", "") })
            KnopfRund(if (emojiAuswahl) "Schließen" else "Riesen-Emoji", onClick = { emojiAuswahl = !emojiAuswahl })
            KnopfRund("Galerie", onClick = {
                galerie.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            })
        }
        Row(
            Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(Flaeche).clickable {
                    val f = File(File(ctx.cacheDir, "kamera").apply { mkdirs() }, "foto_${System.currentTimeMillis()}.jpg")
                    fotoDatei = f
                    kamera.launch(FileProvider.getUriForFile(ctx, "de.familienfunk.app.files", f))
                },
                contentAlignment = Alignment.Center,
            ) { Text("📷", fontSize = 22.sp) }
            Spacer(Modifier.width(8.dp))
            TextField(
                value = text, onValueChange = { text = it },
                placeholder = { Text("Nachricht …", color = Grau) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(24.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Flaeche, unfocusedContainerColor = Flaeche,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    focusedTextColor = Weiss, unfocusedTextColor = Weiss, cursorColor = Orange,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = {
                    Zentrale.sendeText(chat, text); text = ""
                }),
                maxLines = 4,
            )
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(Orange).clickable {
                    Zentrale.sendeText(chat, text); text = ""
                },
                contentAlignment = Alignment.Center,
            ) { Text("➤", color = Grund, fontSize = 22.sp) }
        }
    }

    grossesBild?.let { pfad ->
        Dialog(onDismissRequest = { grossesBild = null }) {
            Box(Modifier.fillMaxWidth().clickable { grossesBild = null }) {
                Bild(pfad, 2000, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)))
            }
        }
    }
}

@Composable
fun Blase(n: Nachricht, zeigeName: Boolean, oeffneBild: (String) -> Unit) {
    val ausrichtung = if (n.meine) Alignment.End else Alignment.Start
    Column(Modifier.fillMaxWidth(), horizontalAlignment = ausrichtung) {
        when (n.art) {
            "emoji" -> {
                if (zeigeName && !n.meine) Text(n.vonName, color = Grau, fontSize = 12.sp)
                Text(n.text, fontSize = 72.sp)
            }
            "stups" -> Text(
                if (n.meine) "Du hast angestupst" else "${n.vonName} hat dich angestupst!",
                color = Orange, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF2A1F14))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
            "foto" -> {
                if (zeigeName && !n.meine) Text(n.vonName, color = Grau, fontSize = 12.sp)
                val pfad = n.datei
                if (pfad != null) Bild(
                    pfad, 700,
                    Modifier.widthIn(max = 250.dp).heightIn(max = 320.dp).clip(RoundedCornerShape(18.dp))
                        .clickable { oeffneBild(pfad) },
                )
            }
            else -> Column(
                Modifier.widthIn(max = 290.dp).clip(
                    if (n.meine) RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp)
                    else RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp),
                ).background(if (n.meine) Orange else Flaeche).padding(horizontal = 14.dp, vertical = 9.dp),
            ) {
                if (zeigeName && !n.meine) {
                    val p = Zentrale.person(n.von)
                    Text(n.vonName, color = farbe(p?.farbe ?: 0), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(n.text, color = if (n.meine) Grund else Weiss, fontSize = 16.sp)
            }
        }
        val status = if (!n.meine) "" else when {
            n.zugestellt -> " · angekommen"
            Zentrale.wartetAuf(n) > 0 -> " · wartet"
            else -> ""
        }
        Text(uhrzeit(n.zeit) + status, color = Grau, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp, start = 4.dp, end = 4.dp))
    }
}

@Composable
fun Bild(pfad: String, max: Int, modifier: Modifier) {
    val bild by produceState<ImageBitmap?>(null, pfad) {
        value = withContext(Dispatchers.IO) { ladeBild(pfad, max) }
    }
    val b = bild
    if (b == null) Box(modifier.size(200.dp, 150.dp).background(Flaeche))
    else Image(b, contentDescription = "Foto", modifier = modifier, contentScale = ContentScale.Fit)
}

/** Lädt ein Foto verkleinert und richtig gedreht */
fun ladeBild(pfad: String, max: Int): ImageBitmap? = try {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(pfad, o)
    var stufe = 1
    while (o.outWidth / (stufe * 2) >= max || o.outHeight / (stufe * 2) >= max) stufe *= 2
    val roh = BitmapFactory.decodeFile(pfad, BitmapFactory.Options().apply { inSampleSize = stufe })
    val drehung = when (ExifInterface(pfad).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }
    val fertig: Bitmap = if (drehung == 0f) roh
    else Bitmap.createBitmap(roh, 0, 0, roh.width, roh.height, Matrix().apply { postRotate(drehung) }, true)
    fertig.asImageBitmap()
} catch (e: Exception) { null }

// ---------------- Funk ----------------

@Composable
fun FunkBildschirm(zurueck: () -> Unit) {
    val ctx = LocalContext.current
    BackHandler(onBack = zurueck)
    val personen by Zentrale.personen.collectAsState()
    val funkt by Zentrale.funkt.collectAsState()
    val tick = takt()
    val jetzt = remember(tick) { System.currentTimeMillis() }
    val daheim = personen.values.filter { it.daheim(jetzt) }
    var spreche by remember { mutableStateOf(false) }
    var durchsage by remember { mutableStateOf(false) }
    var mikroOk by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val mikroFragen = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { mikroOk = it }
    DisposableEffect(Unit) { onDispose { Zentrale.funk.loslassen() } }

    val groesse by animateFloatAsState(
        if (spreche) 1.1f else 1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy), label = "knopf",
    )

    Column(Modifier.fillMaxSize().systemBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable(onClick = zurueck),
                contentAlignment = Alignment.Center,
            ) { Text("‹", fontSize = 34.sp, color = Weiss) }
            Column(Modifier.weight(1f)) {
                Text("KANAL", color = Grau, fontSize = 12.sp)
                Text("Familie", fontWeight = FontWeight.Bold, fontSize = 22.sp)
            }
            Text(
                if (daheim.isEmpty()) "niemand da" else "${daheim.size} hören zu",
                color = if (daheim.isEmpty()) Grau else Gruen, fontSize = 14.sp,
                modifier = Modifier.padding(end = 12.dp),
            )
        }
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            daheim.forEach { Kreis(it.name, it.farbe, 40) }
        }

        Spacer(Modifier.weight(1f))
        val f = funkt
        Text(
            when {
                f != null && f.durchsage -> "Durchsage von ${f.name}"
                f != null -> "${f.name} funkt …"
                spreche && durchsage -> "Durchsage läuft …"
                spreche -> "Du funkst …"
                daheim.isEmpty() -> "Gerade ist niemand sonst im WLAN"
                else -> "Gedrückt halten und sprechen"
            },
            color = if (f != null || spreche) Orange else Grau, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp),
        )
        Spacer(Modifier.height(28.dp))

        Box(
            Modifier.size(270.dp).clip(CircleShape).border(2.dp, Orange.copy(alpha = if (spreche) 0.6f else 0.2f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(200.dp).scale(groesse).clip(CircleShape)
                    .background(if (spreche) Color(0xFFFFA64D) else Orange)
                    .pointerInput(mikroOk) {
                        detectTapGestures(onPress = {
                            if (!mikroOk) { mikroFragen.launch(Manifest.permission.RECORD_AUDIO); return@detectTapGestures }
                            durchsage = false
                            spreche = Zentrale.funk.sprechen(false)
                            Hinweise.ruetteln(ctx, false)
                            tryAwaitRelease()
                            Zentrale.funk.loslassen()
                            spreche = false
                        })
                    },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("🎙", fontSize = 56.sp)
                    Text("HALTEN", color = Grund, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                }
            }
        }
        Spacer(Modifier.weight(1f))

        Box(
            Modifier.padding(16.dp).fillMaxWidth().height(60.dp).clip(RoundedCornerShape(16.dp))
                .background(if (spreche && durchsage) Rot else Color(0xFF2A1416))
                .border(2.dp, Rot, RoundedCornerShape(16.dp))
                .pointerInput(mikroOk) {
                    detectTapGestures(onPress = {
                        if (!mikroOk) { mikroFragen.launch(Manifest.permission.RECORD_AUDIO); return@detectTapGestures }
                        durchsage = true
                        spreche = Zentrale.funk.sprechen(true)
                        Hinweise.ruetteln(ctx, false)
                        tryAwaitRelease()
                        Zentrale.funk.loslassen()
                        spreche = false
                    })
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "Durchsage an alle halten (auch lautlose Handys)",
                color = if (spreche && durchsage) Weiss else Color(0xFFFF7A7E), fontWeight = FontWeight.Bold, fontSize = 15.sp,
            )
        }
    }
}

// ---------------- Riesen-Emoji & Anstupsen ----------------

@Composable
fun EffektSchicht() {
    var aktiv by remember { mutableStateOf<Effekt?>(null) }
    LaunchedEffect(Unit) {
        Zentrale.effekte.collect { e ->
            aktiv = e
            delay(2600)
            aktiv = null
        }
    }
    val e = aktiv
    val groesse by animateFloatAsState(
        if (e != null) 1f else 0.2f, spring(dampingRatio = Spring.DampingRatioHighBouncy, stiffness = Spring.StiffnessLow),
        label = "effekt",
    )
    if (e != null) {
        Box(
            Modifier.fillMaxSize().background(Color(0xAA000000)).clickable { aktiv = null },
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (e.art == "stups") "👉" else e.text, fontSize = 180.sp, modifier = Modifier.scale(groesse))
                Text(
                    if (e.art == "stups") "${e.vonName} stupst dich an!" else "${e.vonName} schickt dir das!",
                    color = Weiss, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

// ---------------- Einrichtung ----------------

@Composable
fun Einrichtung(abbrechen: (() -> Unit)?, fertig: (String, Int) -> Unit) {
    var name by remember { mutableStateOf(Zentrale.meinName.value) }
    var farbIndex by remember { mutableStateOf(Zentrale.meineFarbe) }
    if (abbrechen != null) BackHandler(onBack = abbrechen)
    Column(
        Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Spacer(Modifier.height(20.dp))
        Text("Familienfunk", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Orange)
        Text("Chat und Funk für die Familie – nur im eigenen WLAN, ohne Internet.", color = Grau, fontSize = 16.sp)
        Text("Wie heißt du?", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        TextField(
            value = name, onValueChange = { name = it.take(30) }, singleLine = true,
            placeholder = { Text("Dein Name", color = Grau) },
            modifier = Modifier.fillMaxWidth(),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Flaeche, unfocusedContainerColor = Flaeche,
                focusedTextColor = Weiss, unfocusedTextColor = Weiss, cursorColor = Orange,
                focusedIndicatorColor = Orange,
            ),
        )
        Text("Deine Farbe", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            PersonenFarben.forEachIndexed { i, c ->
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(c)
                        .border(3.dp, if (i == farbIndex) Weiss else Color.Transparent, CircleShape)
                        .clickable { farbIndex = i },
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Kreis(name.ifBlank { "?" }, farbIndex, 64)
            Text("So sehen dich die anderen", color = Grau, modifier = Modifier.padding(start = 14.dp))
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (abbrechen != null) KnopfRund("Abbrechen", onClick = abbrechen, modifier = Modifier.weight(1f))
            KnopfRund(
                "Los geht’s", hell = true, modifier = Modifier.weight(1f),
                onClick = { if (name.isNotBlank()) fertig(name, farbIndex) },
            )
        }
    }
}
