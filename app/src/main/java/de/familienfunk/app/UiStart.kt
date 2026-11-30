package de.familienfunk.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.io.File

// ---------------- Gerüst ----------------

@Composable
fun FunkApp(ziel: MutableState<String?>) {
    val ctx = LocalContext.current
    val name by Zentrale.meinName.collectAsState()
    var seite by remember { mutableStateOf("start") }
    /** Foto, das gerade bemalt wird, und für welchen Chat */
    var kritzel by remember { mutableStateOf<Pair<String, String>?>(null) }

    if (name.isBlank() || seite == "profil") {
        Einrichtung(abbrechen = if (name.isBlank()) null else ({ seite = "start" })) { n, f ->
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
        Aktualisierung.pruefe(ctx)
    }
    LaunchedEffect(ziel.value) {
        ziel.value?.let { seite = "chat:$it"; kritzel = null; ziel.value = null }
    }

    Box(Modifier.fillMaxSize()) {
        val k = kritzel
        when {
            k != null -> KritzelBildschirm(k.second, abbrechen = { kritzel = null }) { datei ->
                Zentrale.sendeFoto(k.first, datei)
                kritzel = null
            }
            seite.startsWith("chat:") -> ChatBildschirm(
                chat = seite.removePrefix("chat:"),
                zurueck = { seite = "start" },
                funken = { seite = "funk" },
                kritzeln = { pfad -> kritzel = seite.removePrefix("chat:") to pfad },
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

// ---------------- Start ----------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StartBildschirm(oeffne: (String) -> Unit, funken: () -> Unit, profil: () -> Unit) {
    val ctx = LocalContext.current
    val tick = takt()
    val personen by Zentrale.personen.collectAsState()
    val chats by Zentrale.chats.collectAsState()
    val ungelesen by Zentrale.ungelesen.collectAsState()
    val name by Zentrale.meinName.collectAsState()
    val meineLaune by Zentrale.laune.collectAsState()
    val neu by Aktualisierung.neu.collectAsState()
    val laden by Aktualisierung.laden.collectAsState()
    val wlan = remember(tick) { imWlan(ctx) }
    val akkuOk = remember(tick) { akkuFrei(ctx) }
    val jetzt = remember(tick) { System.currentTimeMillis() }
    var meldung by remember { mutableStateOf<String?>(null) }
    var launeWahl by remember { mutableStateOf(false) }
    var entfernen by remember { mutableStateOf<Person?>(null) }
    LaunchedEffect(meldung) { if (meldung != null) { delay(2500); meldung = null } }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Familienfunk", fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Box(Modifier.clip(CircleShape).clickable { launeWahl = true }) {
                Kreis(name, Zentrale.meineFarbe, 46, id = Zentrale.meineId, laune = meineLaune)
            }
        }
        Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (wlan) Gruen else Rot))
            Spacer(Modifier.width(8.dp))
            Text(if (wlan) "Im WLAN" else "Kein WLAN – Nachrichten warten", color = Grau, fontSize = 14.sp)
        }

        neu?.let { n ->
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp)).background(Color(0xFF14261C))
                    .clickable { Aktualisierung.installiere(ctx) }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Neue Version 1.${n.nummer}", fontWeight = FontWeight.Bold, color = Gruen)
                    Text(
                        when (val l = laden) {
                            null -> "Tippen zum Aktualisieren"
                            -1 -> "Hat nicht geklappt – nochmal tippen"
                            else -> "Lädt … $l %"
                        },
                        color = Weiss, fontSize = 14.sp,
                    )
                }
                Text("⬇", fontSize = 24.sp, color = Gruen)
            }
        }

        if (!akkuOk) {
            Column(
                Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp)).background(OrangeDunkel).padding(14.dp),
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
            "Wer ist da", color = Grau, fontSize = 13.sp,
            modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 8.dp),
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            personen.values.sortedWith(compareBy({ !it.daheim(jetzt) }, { it.name })).forEach { p ->
                val da = p.daheim(jetzt)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(58.dp).clip(RoundedCornerShape(12.dp))
                        .combinedClickable(onClick = { oeffne(p.id) }, onLongClick = { entfernen = p }),
                ) {
                    Kreis(p.name, p.farbe, 50, daheim = da, gedimmt = !da, id = p.id, laune = if (da) p.laune else "")
                    Text(
                        p.name, fontSize = 12.sp, color = if (da) Weiss else Grau, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        if (personen.isEmpty()) {
            Text(
                "Noch niemand gefunden. Installiere Familienfunk auf einem zweiten Handy im selben WLAN – die Handys finden sich von selbst.",
                color = Grau, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp),
            )
        }

        Spacer(Modifier.height(10.dp))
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
                    if (chat == FAMILIE) FamilienKreis(52) else Kreis(p?.name ?: "?", p?.farbe ?: 0, 52, id = chat)
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(if (chat == FAMILIE) "Familie" else p?.name ?: "?", fontWeight = FontWeight.Bold, fontSize = 16.sp)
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

        meldung?.let {
            Text(it, color = Gelb, fontSize = 14.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.weight(1f).height(60.dp).clip(RoundedCornerShape(30.dp)).background(Orange).clickable(onClick = funken),
                contentAlignment = Alignment.Center,
            ) { Text("Funken", color = Grund, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
            Box(
                Modifier.weight(1f).height(60.dp).clip(RoundedCornerShape(30.dp))
                    .background(Color(0xFF2A2410)).border(2.dp, Gelb, RoundedCornerShape(30.dp))
                    .clickable {
                        val n = Zentrale.klingeln()
                        meldung = if (n > 0) "Geklingelt bei $n" else "Gerade ist niemand zuhause"
                    },
                contentAlignment = Alignment.Center,
            ) { Text("🔔 Klingeln", color = Gelb, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
        }
    }

    if (launeWahl) {
        Dialog(onDismissRequest = { launeWahl = false }) {
            Column(
                Modifier.clip(RoundedCornerShape(22.dp)).background(FlaecheHell).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Wie ist deine Laune?", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                LAUNEN.chunked(2).forEach { reihe ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        reihe.forEach { l ->
                            val an = l == meineLaune
                            Box(
                                Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                                    .background(if (an) OrangeDunkel else Flaeche)
                                    .border(1.dp, if (an) Orange else Color.Transparent, RoundedCornerShape(14.dp))
                                    .clickable { Zentrale.setzeLaune(if (an) "" else l); launeWahl = false }
                                    .padding(12.dp),
                            ) { Text(l, fontSize = 15.sp, color = if (an) Orange else Weiss) }
                        }
                        if (reihe.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(4.dp))
                KnopfRund("Name und Foto ändern", onClick = { launeWahl = false; profil() }, modifier = Modifier.fillMaxWidth())
            }
        }
    }

    entfernen?.let { p ->
        Dialog(onDismissRequest = { entfernen = null }) {
            Column(Modifier.clip(RoundedCornerShape(22.dp)).background(FlaecheHell).padding(18.dp)) {
                Text("${p.name} entfernen?", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Der Chat mit dieser Person wird auch gelöscht. Ist sie wieder im WLAN, taucht sie neu auf.",
                    color = Grau, fontSize = 14.sp,
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KnopfRund("Abbrechen", onClick = { entfernen = null }, modifier = Modifier.weight(1f))
                    KnopfRund(
                        "Entfernen", hintergrund = Rot, schrift = Weiss, modifier = Modifier.weight(1f),
                        onClick = { Zentrale.entfernePerson(p.id); entfernen = null },
                    )
                }
            }
        }
    }
}

@Composable
fun FamilienKreis(groesse: Int) {
    Box(Modifier.size(groesse.dp).clip(CircleShape).background(Orange), contentAlignment = Alignment.Center) {
        Text("⌂", color = Grund, fontSize = (groesse * 0.52).sp, fontWeight = FontWeight.Bold)
    }
}

// ---------------- Einrichtung / Profil ----------------

@Composable
fun Einrichtung(abbrechen: (() -> Unit)?, fertig: (String, Int) -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(Zentrale.meinName.value) }
    var farbIndex by remember { mutableIntStateOf(Zentrale.meineFarbe) }
    val galerie = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val f = File(File(ctx.cacheDir, "kamera").apply { mkdirs() }, "profil_${System.currentTimeMillis()}.jpg")
            ctx.contentResolver.openInputStream(uri)?.use { ein -> f.outputStream().use { ein.copyTo(it) } }
            Zentrale.setzeMeinBild(f)
        }
    }
    if (abbrechen != null) BackHandler(onBack = abbrechen)
    Column(
        Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Familienfunk", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Orange)
        Text("Chat und Funk für die Familie – nur im eigenen WLAN, ohne Internet.", color = Grau, fontSize = 16.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.clip(CircleShape).clickable {
                galerie.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }) { Kreis(name.ifBlank { "?" }, farbIndex, 84, id = Zentrale.meineId) }
            Column(Modifier.padding(start = 16.dp)) {
                Text("So sehen dich die anderen", color = Grau)
                Spacer(Modifier.height(6.dp))
                KnopfRund("Profilfoto wählen", onClick = {
                    galerie.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                })
            }
        }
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
        Text("Deine Farbe (wenn kein Foto)", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            PersonenFarben.forEachIndexed { i, c ->
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(c)
                        .border(3.dp, if (i == farbIndex) Weiss else Color.Transparent, CircleShape)
                        .clickable { farbIndex = i },
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Text("Version 1.${Aktualisierung.meineNummer(ctx)}", color = Grau, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (abbrechen != null) KnopfRund("Abbrechen", onClick = abbrechen, modifier = Modifier.weight(1f))
            KnopfRund(
                "Los geht’s", hell = true, modifier = Modifier.weight(1f),
                onClick = { if (name.isNotBlank()) fertig(name, farbIndex) },
            )
        }
    }
}
