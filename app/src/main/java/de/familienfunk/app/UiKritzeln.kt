package de.familienfunk.app

import android.graphics.Bitmap
import android.graphics.Paint
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

/** Ein Strich oder Stempel – alle Punkte in Bild-Koordinaten. */
private class Strich(val farbe: Color, val breite: Float, val punkte: MutableList<Offset>, val emoji: String? = null)

private val STIFTE = listOf(Color(0xFFFF4FA0), Gelb, Gruen, Color(0xFF2F6FED), Weiss, Color.Black)
private val STEMPEL = listOf("😂", "❤️", "🔥", "👑", "😎", "⭐", "💩", "🎉")

@Composable
fun KritzelBildschirm(pfad: String, abbrechen: () -> Unit, fertig: (File) -> Unit) {
    val ctx = LocalContext.current
    BackHandler(onBack = abbrechen)
    val bild = remember(pfad) { ladeBitmap(pfad, 2048) }
    if (bild == null) { LaunchedEffect(Unit) { abbrechen() }; return }
    val striche = remember { mutableStateListOf<Strich>() }
    var farbe by remember { mutableStateOf(STIFTE.first()) }
    var dick by remember { mutableStateOf(false) }
    var stempel by remember { mutableStateOf<String?>(null) }
    var flaeche by remember { mutableStateOf(IntSize.Zero) }
    var neuzeichnen by remember { mutableIntStateOf(0) }
    val bildBild = remember(bild) { bild.asImageBitmap() }

    // Bild passend einpassen: Maßstab und Versatz
    fun mass(): Triple<Float, Float, Float> {
        if (flaeche.width == 0) return Triple(1f, 0f, 0f)
        val s = minOf(flaeche.width / bild.width.toFloat(), flaeche.height / bild.height.toFloat())
        return Triple(s, (flaeche.width - bild.width * s) / 2, (flaeche.height - bild.height * s) / 2)
    }
    fun zuBild(o: Offset): Offset { val (s, dx, dy) = mass(); return Offset((o.x - dx) / s, (o.y - dy) / s) }
    fun strichBreite() = bild.width * (if (dick) 0.025f else 0.009f)
    fun stempelGroesse() = bild.width * 0.14f

    fun verschicken() {
        val ziel = bild.copy(Bitmap.Config.ARGB_8888, true)
        val c = android.graphics.Canvas(ziel)
        striche.forEach { s ->
            if (s.emoji != null) {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = stempelGroesse(); textAlign = Paint.Align.CENTER }
                c.drawText(s.emoji, s.punkte[0].x, s.punkte[0].y + p.textSize / 3, p)
            } else {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = s.farbe.toArgb(); style = Paint.Style.STROKE; strokeWidth = s.breite
                    strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
                }
                val weg = android.graphics.Path()
                s.punkte.forEachIndexed { i, o -> if (i == 0) weg.moveTo(o.x, o.y) else weg.lineTo(o.x, o.y) }
                if (s.punkte.size == 1) weg.lineTo(s.punkte[0].x + 0.1f, s.punkte[0].y)
                c.drawPath(weg, p)
            }
        }
        val f = File(File(ctx.cacheDir, "kamera").apply { mkdirs() }, "kritzel_${System.currentTimeMillis()}.jpg")
        f.outputStream().use { ziel.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        fertig(f)
    }

    Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            KnopfRund("Abbrechen", onClick = abbrechen)
            Spacer(Modifier.weight(1f))
            KnopfRund("↩ Zurück", onClick = { if (striche.isNotEmpty()) striche.removeAt(striche.lastIndex) })
            Spacer(Modifier.width(8.dp))
            KnopfRund("Verschicken ➤", hell = true, onClick = { verschicken() })
        }
        Box(
            Modifier.weight(1f).fillMaxWidth()
                .onSizeChanged { flaeche = it }
                .pointerInput(stempel) {
                    if (stempel != null) detectTapGestures { o ->
                        striche.add(Strich(Color.White, 0f, mutableListOf(zuBild(o)), stempel))
                    }
                }
                .pointerInput(stempel, farbe, dick) {
                    if (stempel == null) detectDragGestures(
                        onDragStart = { o -> striche.add(Strich(farbe, strichBreite(), mutableListOf(zuBild(o)))) },
                        onDrag = { change, _ ->
                            striche.lastOrNull()?.punkte?.add(zuBild(change.position)); neuzeichnen++
                        },
                    )
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                neuzeichnen.let { }
                val (s, dx, dy) = mass()
                drawImage(
                    bildBild, dstOffset = IntOffset(dx.toInt(), dy.toInt()),
                    dstSize = IntSize((bild.width * s).toInt(), (bild.height * s).toInt()),
                )
                striche.forEach { st ->
                    if (st.emoji != null) {
                        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = stempelGroesse() * s; textAlign = Paint.Align.CENTER }
                        val o = st.punkte[0]
                        drawContext.canvas.nativeCanvas.drawText(st.emoji, o.x * s + dx, o.y * s + dy + p.textSize / 3, p)
                    } else {
                        val weg = Path()
                        st.punkte.forEachIndexed { i, o ->
                            val x = o.x * s + dx; val y = o.y * s + dy
                            if (i == 0) weg.moveTo(x, y) else weg.lineTo(x, y)
                        }
                        if (st.punkte.size == 1) weg.lineTo(st.punkte[0].x * s + dx + 0.1f, st.punkte[0].y * s + dy)
                        drawPath(weg, st.farbe, style = Stroke(st.breite * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            STIFTE.forEach { f ->
                val an = stempel == null && farbe == f
                Box(
                    Modifier.size(if (an) 38.dp else 32.dp).clip(CircleShape).background(f)
                        .border(if (an) 3.dp else 1.dp, if (an) Orange else Grau, CircleShape)
                        .clickable { farbe = f; stempel = null },
                )
            }
            Spacer(Modifier.weight(1f))
            KnopfRund(if (dick) "dick" else "dünn", onClick = { dick = !dick; stempel = null })
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            STEMPEL.forEach { e ->
                Box(
                    Modifier.size(46.dp).clip(CircleShape).background(if (stempel == e) OrangeDunkel else Flaeche)
                        .clickable { stempel = if (stempel == e) null else e },
                    contentAlignment = Alignment.Center,
                ) { Text(e, fontSize = 24.sp) }
            }
        }
        Text(
            if (stempel != null) "Tippe aufs Bild, um $stempel draufzukleben" else "Mit dem Finger malen",
            color = Grau, fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp, bottom = 8.dp),
        )
    }
}

