package de.familienfunk.app

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File

private enum class Fach { KEINS, MENUE, EMOJI, GERAEUSCHE, REGEN }

@Composable
fun ChatBildschirm(chat: String, zurueck: () -> Unit, funken: () -> Unit, kritzeln: (String) -> Unit) {
    val ctx = LocalContext.current
    BackHandler(onBack = zurueck)
    val chats by Zentrale.chats.collectAsState()
    val personen by Zentrale.personen.collectAsState()
    val tipptAlle by Zentrale.tippt.collectAsState()
    val stimme by Zentrale.stimme.collectAsState()
    val nachrichten = chats[chat] ?: emptyList()
    val p = personen[chat]
    val tick = takt(1000)
    val jetzt = remember(tick) { System.currentTimeMillis() }

    DisposableEffect(chat) {
        Zentrale.offenerChat = chat
        Zentrale.gelesen(chat)
        onDispose { if (Zentrale.offenerChat == chat) Zentrale.offenerChat = null }
    }
    LaunchedEffect(nachrichten.size) { Zentrale.gelesen(chat) }

    var text by remember { mutableStateOf("") }
    var fach by remember { mutableStateOf(Fach.KEINS) }
    var grossesBild by remember { mutableStateOf<String?>(null) }
    var reagierenAuf by remember { mutableStateOf<Nachricht?>(null) }
    var fotoDatei by remember { mutableStateOf<File?>(null) }
    var nimmtAuf by remember { mutableStateOf(false) }
    var meldung by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(meldung) { if (meldung != null) { kotlinx.coroutines.delay(3000); meldung = null } }
    fun anrufRechteOk() = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        .all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }
    val anrufRechte = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (anrufRechteOk() && Anruf.anrufen(chat)) ctx.startActivity(android.content.Intent(ctx, AnrufActivity::class.java))
    }
    var spielt by remember { mutableStateOf<String?>(null) }
    val spieler = remember { mutableStateOf<MediaPlayer?>(null) }
    DisposableEffect(Unit) { onDispose { spieler.value?.release() } }

    fun abspielen(n: Nachricht) {
        spieler.value?.release(); spieler.value = null
        if (spielt == n.id) { spielt = null; return }
        val pfad = n.datei ?: return
        try {
            spieler.value = MediaPlayer().apply {
                setDataSource(pfad); prepare(); start()
                setOnCompletionListener { spielt = null }
            }
            spielt = n.id
        } catch (_: Exception) { spielt = null }
    }

    fun neueKameraDatei() = File(File(ctx.cacheDir, "kamera").apply { mkdirs() }, "foto_${System.currentTimeMillis()}.jpg")

    val kamera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = fotoDatei
        if (ok && f != null && f.length() > 0) Zentrale.sendeFoto(chat, f)
    }
    fun fotoMachen() {
        val f = neueKameraDatei()
        fotoDatei = f
        kamera.launch(FileProvider.getUriForFile(ctx, "de.familienfunk.app.files", f))
    }
    val kameraRecht = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) fotoMachen() }
    val galerie = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val f = neueKameraDatei()
            ctx.contentResolver.openInputStream(uri)?.use { ein -> f.outputStream().use { ein.copyTo(it) } }
            Zentrale.sendeFoto(chat, f)
        }
    }
    val kritzelGalerie = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val f = neueKameraDatei()
            ctx.contentResolver.openInputStream(uri)?.use { ein -> f.outputStream().use { ein.copyTo(it) } }
            kritzeln(f.absolutePath)
        }
    }
    var mikroOk by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val mikroFragen = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { mikroOk = it }

    val liste = rememberLazyListState()
    LaunchedEffect(nachrichten.size) {
        if (nachrichten.isNotEmpty()) liste.animateScrollToItem(nachrichten.size - 1)
    }

    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        // Kopf
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = zurueck), contentAlignment = Alignment.Center) {
                Text("‹", fontSize = 34.sp, color = Weiss)
            }
            if (chat == FAMILIE) FamilienKreis(42)
            else Kreis(p?.name ?: "?", p?.farbe ?: 0, 42, id = chat, laune = if (p?.daheim(jetzt) == true) p.laune else "")
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(if (chat == FAMILIE) "Familie" else p?.name ?: "?", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                val tippende = (tipptAlle[chat] ?: emptyMap()).filter { it.value > jetzt }.keys
                val status = when {
                    tippende.isNotEmpty() -> tippende.joinToString(", ") + " tippt …"
                    chat == FAMILIE -> "${personen.values.count { it.daheim(jetzt) } + 1} zuhause"
                    p?.daheim(jetzt) == true -> launeText(p.laune).ifBlank { "zuhause" }
                    else -> "nicht im WLAN – Nachrichten warten"
                }
                Text(status, color = if (status.contains("warten")) Grau else Gruen, fontSize = 12.sp)
            }
            if (chat != FAMILIE) KopfKnopf("📹") {
                if (!anrufRechteOk()) anrufRechte.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                else if (Anruf.anrufen(chat)) ctx.startActivity(android.content.Intent(ctx, AnrufActivity::class.java))
                else meldung = if (Anruf.stand.value != null) "Es läuft schon ein Anruf" else "${p?.name ?: "Die Person"} ist gerade nicht im WLAN"
            }
            KopfKnopf("📻", onClick = funken)
        }
        meldung?.let { Text(it, color = Gelb, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp)) }
        HorizontalDivider(color = Flaeche)

        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
            state = liste,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
        ) {
            items(nachrichten, key = { it.id }) { n ->
                Blase(
                    n, zeigeName = chat == FAMILIE, spielt = spielt == n.id,
                    oeffneBild = { grossesBild = it }, lange = { reagierenAuf = n }, abspielen = { abspielen(n) },
                )
            }
        }

        // Fächer
        when (fach) {
            Fach.EMOJI -> LazyVerticalGrid(
                GridCells.Adaptive(52.dp), Modifier.fillMaxWidth().height(220.dp).padding(horizontal = 8.dp),
            ) {
                items(RIESEN_EMOJIS) { e ->
                    Box(
                        Modifier.size(52.dp).clip(CircleShape).clickable {
                            Zentrale.sendeEffekt(chat, "emoji", "$e|${ANIMATIONEN.random()}"); fach = Fach.KEINS
                        },
                        contentAlignment = Alignment.Center,
                    ) { Text(e, fontSize = 30.sp) }
                }
            }
            Fach.GERAEUSCHE -> Column(
                Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF1A1D21)).padding(10.dp),
            ) {
                Text("Geräusche – spielt bei allen, die zuhause sind", color = Grau, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Klang.GERAEUSCHE.forEach { g ->
                        Column(
                            Modifier.weight(1f).height(58.dp).clip(RoundedCornerShape(12.dp)).background(FlaecheHell)
                                .clickable { Zentrale.geraeusch(chat, g.schluessel) },
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                        ) {
                            Text(g.emoji, fontSize = 22.sp)
                            Text(g.name, fontSize = 11.sp, color = Weiss)
                        }
                    }
                }
            }
            Fach.REGEN -> Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                REGEN.forEach { r ->
                    KnopfRund("${r.zeichen.first()} ${r.name}", onClick = { Zentrale.regen(chat, r.schluessel); fach = Fach.KEINS })
                }
            }
            Fach.MENUE -> Column(
                Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp)).background(Color(0xFF1A1D21)).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val eintraege = listOf<Triple<String, String, () -> Unit>>(
                    Triple("😜", "Riesen-Emoji") { fach = Fach.EMOJI },
                    Triple("🎉", "Regen") { fach = Fach.REGEN },
                    Triple("📯", "Geräusche") { fach = Fach.GERAEUSCHE },
                    Triple("👉", "Stupsen") { Zentrale.sendeEffekt(chat, "stups", ""); fach = Fach.KEINS },
                    Triple("🖍", "Kritzeln") {
                        fach = Fach.KEINS
                        kritzelGalerie.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    Triple("🖼", "Galerie") {
                        fach = Fach.KEINS
                        galerie.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                )
                eintraege.chunked(2).forEach { reihe ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        reihe.forEach { (zeichen, name, tun) ->
                            Row(
                                Modifier.weight(1f).height(50.dp).clip(RoundedCornerShape(12.dp)).background(Flaeche)
                                    .clickable(onClick = tun).padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(zeichen, fontSize = 22.sp)
                                Spacer(Modifier.width(10.dp))
                                Text(name, fontSize = 14.sp, color = Weiss)
                            }
                        }
                    }
                }
            }
            Fach.KEINS -> {}
        }

        Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(if (fach != Fach.KEINS) Orange else Flaeche)
                    .clickable { fach = if (fach == Fach.KEINS) Fach.MENUE else Fach.KEINS },
                contentAlignment = Alignment.Center,
            ) { Text(if (fach != Fach.KEINS) "✕" else "+", fontSize = 24.sp, color = if (fach != Fach.KEINS) Grund else Weiss) }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(Flaeche).clickable {
                    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) fotoMachen()
                    else kameraRecht.launch(Manifest.permission.CAMERA)
                },
                contentAlignment = Alignment.Center,
            ) { Text("📷", fontSize = 22.sp) }
            Spacer(Modifier.width(8.dp))
            if (nimmtAuf) {
                Box(
                    Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(26.dp)).background(Color(0xFF3A1416)),
                    contentAlignment = Alignment.Center,
                ) { Text("● Aufnahme · ${stimmeName(stimme)} – loslassen zum Senden", color = Color(0xFFFF7A7E), fontSize = 13.sp) }
            } else {
                TextField(
                    value = text,
                    onValueChange = { text = it; if (it.isNotBlank()) Zentrale.tippe(chat) },
                    placeholder = { Text("Nachricht …", color = Grau) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(24.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Flaeche, unfocusedContainerColor = Flaeche,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                        focusedTextColor = Weiss, unfocusedTextColor = Weiss, cursorColor = Orange,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { Zentrale.sendeText(chat, text); text = "" }),
                    maxLines = 4,
                )
            }
            Spacer(Modifier.width(8.dp))
            if (text.isNotBlank()) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(Orange).clickable {
                        Zentrale.sendeText(chat, text); text = ""
                    },
                    contentAlignment = Alignment.Center,
                ) { Text("➤", color = Grund, fontSize = 22.sp) }
            } else {
                // Gedrückt halten = Sprachnachricht
                Box(
                    Modifier.size(if (nimmtAuf) 60.dp else 48.dp).clip(CircleShape)
                        .background(if (nimmtAuf) Rot else Orange)
                        .pointerInput(mikroOk, stimme) {
                            detectTapGestures(onPress = {
                                if (!mikroOk) { mikroFragen.launch(Manifest.permission.RECORD_AUDIO); return@detectTapGestures }
                                val a = Sprachaufnahme(stimme)
                                if (!a.start()) return@detectTapGestures
                                nimmtAuf = true
                                tryAwaitRelease()
                                nimmtAuf = false
                                Zentrale.sendeSprache(chat, a.stopp())
                            })
                        },
                    contentAlignment = Alignment.Center,
                ) { Text("🎙", fontSize = 22.sp) }
            }
        }
    }

    grossesBild?.let { pfad ->
        Dialog(onDismissRequest = { grossesBild = null }) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Bild(pfad, 2000, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { grossesBild = null })
                Spacer(Modifier.height(12.dp))
                KnopfRund("Bemalen und verschicken", hell = true, onClick = { grossesBild = null; kritzeln(pfad) })
            }
        }
    }

    reagierenAuf?.let { n ->
        Dialog(onDismissRequest = { reagierenAuf = null }) {
            Row(
                Modifier.clip(RoundedCornerShape(30.dp)).background(FlaecheHell).padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                REAKTIONEN.forEach { r ->
                    Box(
                        Modifier.size(52.dp).clip(CircleShape)
                            .background(if (n.reaktionen[Zentrale.meineId] == r) OrangeDunkel else Color.Transparent)
                            .clickable { Zentrale.reagiere(n, r); reagierenAuf = null },
                        contentAlignment = Alignment.Center,
                    ) { Text(r, fontSize = 28.sp) }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Blase(
    n: Nachricht,
    zeigeName: Boolean,
    spielt: Boolean,
    oeffneBild: (String) -> Unit,
    lange: () -> Unit,
    abspielen: () -> Unit,
) {
    if (n.art == "info") {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                n.text, color = Gelb, fontSize = 13.sp, textAlign = TextAlign.Center,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF2A2410))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        return
    }
    val ausrichtung = if (n.meine) Alignment.End else Alignment.Start
    Column(Modifier.fillMaxWidth(), horizontalAlignment = ausrichtung) {
        if (zeigeName && !n.meine && n.art != "text") Text(n.vonName, color = Grau, fontSize = 12.sp)
        Box(Modifier.combinedClickable(onClick = {
            when (n.art) {
                "foto" -> n.datei?.let(oeffneBild)
                "sprache" -> abspielen()
            }
        }, onLongClick = lange)) {
            when (n.art) {
                "emoji" -> Text(n.text.substringBefore("|"), fontSize = 72.sp)
                "stups" -> Text(
                    if (n.meine) "👉 Du hast angestupst" else "👉 ${n.vonName} hat dich angestupst!",
                    color = Orange, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(OrangeDunkel)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
                "foto" -> n.datei?.let { pfad ->
                    Bild(pfad, 700, Modifier.widthIn(max = 250.dp).heightIn(max = 320.dp).clip(RoundedCornerShape(18.dp)))
                }
                "sprache" -> {
                    val dauer = remember(n.datei) { n.datei?.let { Wav.dauer(File(it)) } ?: 0 }
                    Row(
                        Modifier.width(240.dp).clip(RoundedCornerShape(18.dp))
                            .background(if (n.meine) Orange else Flaeche).padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val vorne = if (n.meine) Grund else Weiss
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).background(if (n.meine) Grund else Color(0xFF8A5CF6)),
                            contentAlignment = Alignment.Center,
                        ) { Text(if (spielt) "■" else "▶", color = if (n.meine) Orange else Weiss, fontSize = 14.sp) }
                        Row(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                            listOf(8, 16, 22, 12, 18, 6, 14, 20, 10).forEach { h ->
                                Box(Modifier.width(3.dp).height(h.dp).clip(RoundedCornerShape(2.dp)).background(vorne.copy(alpha = 0.8f)))
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("0:${dauer.toString().padStart(2, '0')}", color = vorne, fontSize = 12.sp)
                            if (n.text != "normal") Text(stimmeName(n.text), color = vorne, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                else -> Column(
                    Modifier.widthIn(max = 290.dp).clip(
                        if (n.meine) RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp) else RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp),
                    ).background(if (n.meine) Orange else Flaeche).padding(horizontal = 14.dp, vertical = 9.dp),
                ) {
                    if (zeigeName && !n.meine) {
                        val p = Zentrale.person(n.von)
                        Text(n.vonName, color = farbe(p?.farbe ?: 0), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text(n.text, color = if (n.meine) Grund else Weiss, fontSize = 16.sp)
                }
            }
        }
        if (n.reaktionen.isNotEmpty()) {
            val gezaehlt = n.reaktionen.values.groupingBy { it }.eachCount()
            Row(
                Modifier.offset(y = (-4).dp).clip(RoundedCornerShape(12.dp)).background(FlaecheHell)
                    .clickable(onClick = lange).padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                gezaehlt.forEach { (e, z) -> Text(if (z > 1) "$e$z " else "$e ", fontSize = 14.sp) }
            }
        }
        val status = if (!n.meine) "" else when {
            n.zugestellt -> " · angekommen"
            Zentrale.wartetAuf(n) > 0 -> " · wartet"
            else -> ""
        }
        Text(uhrzeit(n.zeit) + status, color = Grau, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

@Composable
private fun KopfKnopf(zeichen: String, onClick: () -> Unit) {
    Box(
        Modifier.size(46.dp).clip(CircleShape).background(Flaeche).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(zeichen, fontSize = 22.sp) }
}
