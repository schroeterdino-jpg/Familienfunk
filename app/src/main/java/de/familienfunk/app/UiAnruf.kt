package de.familienfunk.app

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import java.util.concurrent.Executors

@Composable
fun AnrufBildschirm(fertig: () -> Unit) {
    val ctx = LocalContext.current
    val stand by Anruf.stand.collectAsState()
    val gegenueber by Anruf.bild.collectAsState()
    val stumm by Anruf.stumm.collectAsState()
    var vorne by remember { mutableStateOf(true) }
    takt(1000)
    BackHandler { Anruf.auflegen() }

    fun hatRechte() = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        .all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }
    var rechteOk by remember { mutableStateOf(hatRechte()) }
    var nachRechtenAnnehmen by remember { mutableStateOf(false) }
    val rechte = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        rechteOk = hatRechte()
        if (nachRechtenAnnehmen) { nachRechtenAnnehmen = false; Anruf.annehmen() }
    }
    LaunchedEffect(Unit) { if (!rechteOk && stand?.phase != AnrufPhase.KLINGELT) rechte.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }

    // Anruf vorbei → Fenster zu
    LaunchedEffect(stand == null) {
        if (stand == null) { delay(600); if (Anruf.stand.value == null) fertig() }
    }
    val s = stand ?: run {
        Box(Modifier.fillMaxSize().background(Grund), contentAlignment = Alignment.Center) { Text("Anruf beendet", color = Grau) }
        return
    }
    val p = Zentrale.person(s.person)

    Box(Modifier.fillMaxSize().background(Color(0xFF0B0D10))) {
        // Großes Bild: das Gegenüber
        val g = gegenueber
        if (s.phase == AnrufPhase.LAEUFT && g != null) {
            Image(g.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Kreis(s.name, p?.farbe ?: 0, 130, id = s.person)
                Spacer(Modifier.height(18.dp))
                Text(s.name, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text(
                    when (s.phase) {
                        AnrufPhase.KLINGELT -> "ruft dich an – Videoanruf"
                        AnrufPhase.WAEHLT -> "Klingelt …"
                        AnrufPhase.LAEUFT -> "Verbinde Bild …"
                    },
                    color = Grau, fontSize = 16.sp,
                )
            }
        }

        // Kleines Bild: ich selbst (nur wenn die Kamera darf)
        if (rechteOk && s.phase != AnrufPhase.KLINGELT) {
            EigeneKamera(
                vorne,
                Modifier.align(Alignment.TopEnd).systemBarsPadding().padding(14.dp)
                    .size(width = 108.dp, height = 150.dp).clip(RoundedCornerShape(14.dp))
                    .border(2.dp, Orange, RoundedCornerShape(14.dp)),
            )
        }

        if (s.phase == AnrufPhase.LAEUFT) {
            val sek = (System.currentTimeMillis() - s.seit) / 1000
            Text(
                "${s.name} · ${sek / 60}:${(sek % 60).toString().padStart(2, '0')}",
                fontSize = 14.sp,
                modifier = Modifier.align(Alignment.TopStart).systemBarsPadding().padding(16.dp)
                    .clip(RoundedCornerShape(12.dp)).background(Color(0x88000000)).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }

        Row(
            Modifier.align(Alignment.BottomCenter).systemBarsPadding().padding(bottom = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            if (s.phase == AnrufPhase.KLINGELT) {
                RundKnopf("✕", Rot, "Ablehnen") { Anruf.auflegen() }
                RundKnopf("✆", Gruen, "Annehmen") {
                    if (hatRechte()) Anruf.annehmen()
                    else { nachRechtenAnnehmen = true; rechte.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }
                }
            } else {
                RundKnopf(if (stumm) "🔇" else "🎙", if (stumm) Weiss else Flaeche, if (stumm) "Stumm" else "Mikro") {
                    Anruf.stumm.value = !stumm
                }
                RundKnopf("⟲", Flaeche, "Kamera") { vorne = !vorne }
                RundKnopf("✕", Rot, "Auflegen") { Anruf.auflegen() }
            }
        }
    }
}

@Composable
private fun RundKnopf(zeichen: String, farbe: Color, text: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(68.dp).clip(CircleShape).background(farbe).clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Text(zeichen, fontSize = 28.sp, color = if (farbe == Weiss) Grund else Weiss) }
        Text(text, fontSize = 12.sp, color = Weiss, modifier = Modifier.padding(top = 6.dp))
    }
}

/** Eigene Kamera: zeigt die Vorschau und schickt die Bilder ans Gegenüber */
@Composable
private fun EigeneKamera(vorne: Boolean, modifier: Modifier) {
    val ctx = LocalContext.current
    val besitzer = LocalLifecycleOwner.current
    val vorschau = remember {
        PreviewView(ctx).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val arbeiter = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(vorne) {
        val zukunft = ProcessCameraProvider.getInstance(ctx)
        var anbieter: ProcessCameraProvider? = null
        zukunft.addListener({
            try {
                val a = zukunft.get()
                anbieter = a
                a.unbindAll()
                val bild = Preview.Builder().build().also { it.setSurfaceProvider(vorschau.surfaceProvider) }
                val analyse = ImageAnalysis.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder().setResolutionStrategy(
                            ResolutionStrategy(
                                android.util.Size(320, 240),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                            ),
                        ).build(),
                    )
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analyse.setAnalyzer(arbeiter) { img ->
                    try {
                        if (Anruf.laeuft()) Anruf.sendeBild(img.toBitmap(), img.imageInfo.rotationDegrees)
                    } catch (_: Exception) {
                    } finally { img.close() }
                }
                val wahl = if (vorne) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                a.bindToLifecycle(besitzer, wahl, bild, analyse)
            } catch (_: Exception) {}
        }, ContextCompat.getMainExecutor(ctx))
        onDispose { try { anbieter?.unbindAll() } catch (_: Exception) {} }
    }
    DisposableEffect(Unit) { onDispose { arbeiter.shutdown() } }
    AndroidView({ vorschau }, modifier)
}
