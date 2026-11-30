package de.familienfunk.app

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

@Composable
fun FunkBildschirm(zurueck: () -> Unit) {
    val ctx = LocalContext.current
    BackHandler(onBack = zurueck)
    val personen by Zentrale.personen.collectAsState()
    val funkt by Zentrale.funkt.collectAsState()
    val stimme by Zentrale.stimme.collectAsState()
    val piep by Zentrale.piep.collectAsState()
    takt(2000)
    val daheim = personen.values.filter { it.daheim() }
    var stimmenOffen by remember { mutableStateOf(false) }
    var spricht by remember { mutableStateOf<Boolean?>(null) } // null = still, false = Funk, true = Durchsage
    var mikroOk by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val mikroFragen = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { mikroOk = it }
    DisposableEffect(Unit) { onDispose { Zentrale.funk.loslassen() } }

    val aktiv = spricht != null || funkt != null
    val wellen = rememberInfiniteTransition(label = "wellen")
    val phase by wellen.animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "phase")
    val stimmeEmoji = STIMMEN.firstOrNull { it.schluessel == stimme }?.emoji ?: "🎙"

    fun halten(durchsage: Boolean) = Modifier.pointerInput(mikroOk, durchsage) {
        detectTapGestures(onPress = {
            if (!mikroOk) { mikroFragen.launch(Manifest.permission.RECORD_AUDIO); return@detectTapGestures }
            if (Zentrale.funk.sprechen(durchsage)) {
                spricht = durchsage
                tryAwaitRelease()
                Zentrale.funk.loslassen()
                spricht = null
            }
        })
    }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = zurueck), contentAlignment = Alignment.Center) {
                Text("‹", fontSize = 34.sp, color = Weiss)
            }
            Text("Funk", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("${daheim.size + 1} zuhause", color = Gruen, fontSize = 13.sp)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(-10.dp)) {
            daheim.take(6).forEach { Kreis(it.name, it.farbe, 40, id = it.id) }
        }
        Spacer(Modifier.height(8.dp))
        val zeile = when {
            spricht == true -> "Durchsage läuft – alle hören dich"
            spricht == false -> "Du funkst …"
            funkt != null -> "${funkt!!.name} ${if (funkt!!.durchsage) "macht eine Durchsage" else "funkt"} …"
            daheim.isEmpty() -> "Gerade ist niemand im WLAN"
            else -> "Gedrückt halten und sprechen"
        }
        Text(zeile, color = if (aktiv) Orange else Grau, fontSize = 15.sp, textAlign = TextAlign.Center)

        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val ringFarbe = if (funkt != null && spricht == null) Gruen else Orange
            if (aktiv) Canvas(Modifier.size(320.dp)) {
                for (i in 0 until 3) {
                    val f = (phase + i / 3f) % 1f
                    drawCircle(
                        ringFarbe.copy(alpha = (1f - f) * 0.55f),
                        radius = size.minDimension / 2 * (0.55f + 0.45f * f),
                        style = Stroke(width = 4.dp.toPx()),
                    )
                }
            }
            Box(
                Modifier.size(if (spricht == false) 200.dp else 184.dp).clip(CircleShape)
                    .background(if (spricht == false) OrangeDunkel else Orange)
                    .border(4.dp, Orange.copy(alpha = 0.4f), CircleShape)
                    .then(halten(false)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stimmeEmoji, fontSize = 56.sp)
                    Text(if (spricht == false) "Sprich!" else "FUNKEN", color = Grund, fontWeight = FontWeight.Black, fontSize = 20.sp)
                }
            }
        }

        // Stimmen – klappen erst beim Antippen auf
        KnopfRund(
            "${stimmeEmoji} Stimme: ${stimmeName(stimme)} ${if (stimmenOffen) "▲" else "▼"}",
            onClick = { stimmenOffen = !stimmenOffen }, modifier = Modifier.fillMaxWidth(),
        )
        if (stimmenOffen) Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            STIMMEN.forEach { s ->
                val an = s.schluessel == stimme
                Column(
                    Modifier.weight(1f).height(62.dp).clip(RoundedCornerShape(14.dp))
                        .background(if (an) OrangeDunkel else Flaeche)
                        .border(if (an) 2.dp else 0.dp, if (an) Orange else Color.Transparent, RoundedCornerShape(14.dp))
                        .clickable { Zentrale.setzeStimme(s.schluessel); stimmenOffen = false },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Text(s.emoji, fontSize = 22.sp)
                    Text(s.name, fontSize = 11.sp, color = if (an) Orange else Weiss)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Flaeche).padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Roger-Piep am Ende", modifier = Modifier.weight(1f))
            Switch(
                checked = piep, onCheckedChange = { Zentrale.setzePiep(it); if (it) Klang.piep() },
                colors = SwitchDefaults.colors(checkedTrackColor = Orange, checkedThumbColor = Grund),
            )
        }
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(18.dp))
                .background(if (spricht == true) Rot else Color(0xFF3A1416))
                .then(halten(true)),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("📢 DURCHSAGE an alle", color = if (spricht == true) Weiss else Color(0xFFFF7A7E), fontWeight = FontWeight.Bold)
                Text("halten – auch bei lautlosen Handys", color = Grau, fontSize = 11.sp)
            }
        }
    }
}
