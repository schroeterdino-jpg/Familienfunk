package de.familienfunk.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private class Teilchen(val zeichen: String, val x: Float, val start: Float, val tempo: Float, val dreh: Float, val groesse: Int)

/** Liegt über allem, fängt keine Fingertipper ab. Zeigt Riesen-Emojis, Stupser und Regen. */
@Composable
fun EffektSchicht() {
    var aktuell by remember { mutableStateOf<Effekt?>(null) }
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        Zentrale.effekte.collect { e ->
            val dauer = if (e.art == "regen") 4f else 2.6f
            aktuell = e
            val start = withFrameNanos { it }
            var jetzt = start
            while ((jetzt - start) / 1e9f < dauer) {
                jetzt = withFrameNanos { it }
                t = ((jetzt - start) / 1e9f) / dauer
            }
            aktuell = null
        }
    }
    val e = aktuell ?: return
    val conf = LocalConfiguration.current
    val breite = conf.screenWidthDp.toFloat()
    val hoehe = conf.screenHeightDp.toFloat()

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when (e.art) {
            "regen" -> {
                val sorte = REGEN.firstOrNull { it.schluessel == e.text } ?: REGEN.first()
                val teilchen = remember(e) {
                    List(45) {
                        Teilchen(
                            sorte.zeichen.random(), Random.nextFloat(), Random.nextFloat() * 0.6f,
                            0.8f + Random.nextFloat() * 0.8f, Random.nextFloat() * 360f - 180f, 22 + Random.nextInt(20),
                        )
                    }
                }
                teilchen.forEach { p ->
                    val fort = ((t - p.start * 0.5f) * p.tempo * 1.6f).coerceAtLeast(0f)
                    if (fort in 0f..1.2f) {
                        Text(
                            p.zeichen, fontSize = p.groesse.sp,
                            modifier = Modifier.align(Alignment.TopStart).offset(
                                x = (p.x * (breite - 30)).dp + (sin(fort * 6 + p.x * 10) * 14).dp,
                                y = (-60 + fort * (hoehe + 60)).dp,
                            ).graphicsLayer { rotationZ = p.dreh * fort },
                        )
                    }
                }
                Hinweis("${e.vonName} lässt es regnen ${sorte.zeichen.first()}", t)
            }
            "stups" -> {
                val stoss = abs(sin(t * PI * 6)).toFloat()
                Text(
                    "👉", fontSize = 110.sp,
                    modifier = Modifier.offset(x = (-30 + stoss * 40).dp).graphicsLayer { alpha = blende(t) },
                )
                Hinweis("${e.vonName} stupst dich an!", t)
            }
            else -> {
                val emoji = e.text.substringBefore("|")
                val anim = e.text.substringAfter("|", "wackeln")
                RiesenEmoji(emoji, anim, t)
            }
        }
    }
}

private fun blende(t: Float) = when {
    t < 0.1f -> t / 0.1f
    t > 0.85f -> (1f - t) / 0.15f
    else -> 1f
}.coerceIn(0f, 1f)

@Composable
private fun BoxScope.Hinweis(text: String, t: Float) {
    Text(
        text, fontWeight = FontWeight.Bold, fontSize = 17.sp,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 120.dp)
            .graphicsLayer { alpha = blende(t) }
            .clip(RoundedCornerShape(20.dp)).background(Grund.copy(alpha = 0.85f))
            .padding(horizontal = 18.dp, vertical = 10.dp),
    )
}

@Composable
private fun BoxScope.RiesenEmoji(emoji: String, anim: String, t: Float) {
    val rein = (t / 0.15f).coerceIn(0f, 1f)
    val a = blende(t)
    when (anim) {
        "drehen" -> Text(emoji, fontSize = 150.sp, modifier = Modifier.graphicsLayer {
            rotationZ = t * 720f; scaleX = rein; scaleY = rein; alpha = a
        })
        "huepfen" -> Text(emoji, fontSize = 150.sp, modifier = Modifier.graphicsLayer {
            translationY = -abs(sin(t * PI * 4)).toFloat() * 260f
            val quetsch = 1f - 0.15f * (1f - abs(sin(t * PI * 4)).toFloat())
            scaleX = rein * (2f - quetsch); scaleY = rein * quetsch; alpha = a
        })
        "explodieren" -> {
            val knall = 0.45f
            if (t < knall) {
                val s = 0.6f + t / knall * 0.9f
                Text(emoji, fontSize = 150.sp, modifier = Modifier.graphicsLayer {
                    scaleX = s; scaleY = s; rotationZ = sin(t * 80f) * 8f
                })
            } else {
                val f = (t - knall) / (1f - knall)
                val stuecke = remember(emoji) { List(14) { Random.nextFloat() * 0.4f + it / 14f } }
                stuecke.forEach { w ->
                    val winkel = w * 2 * PI
                    Text(emoji, fontSize = 44.sp, modifier = Modifier.graphicsLayer {
                        translationX = (cos(winkel) * f * 700).toFloat()
                        translationY = (sin(winkel) * f * 700 + f * f * 400).toFloat()
                        rotationZ = f * 540f; alpha = 1f - f
                    })
                }
                Text("💥", fontSize = 120.sp, modifier = Modifier.graphicsLayer {
                    val s = 1f + f; scaleX = s; scaleY = s; alpha = (1f - f * 2).coerceAtLeast(0f)
                })
            }
        }
        else -> Text(emoji, fontSize = 150.sp, modifier = Modifier.graphicsLayer { // wackeln
            rotationZ = sin(t * PI * 10).toFloat() * 18f; scaleX = rein; scaleY = rein; alpha = a
        })
    }
}
