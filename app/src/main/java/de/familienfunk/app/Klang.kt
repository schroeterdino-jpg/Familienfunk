package de.familienfunk.app

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

const val RATE = 16_000

/** Alle Geräusche werden im Code erzeugt – keine Sound-Dateien nötig */
object Klang {

    data class Geraeusch(val schluessel: String, val emoji: String, val name: String)

    val GERAEUSCHE = listOf(
        Geraeusch("applaus", "👏", "Applaus"),
        Geraeusch("hupe", "📯", "Hupe"),
        Geraeusch("trommel", "🥁", "Trommel"),
        Geraeusch("pups", "💨", "Pups"),
        Geraeusch("tusch", "🎺", "Tusch"),
    )

    fun geraeuschName(s: String) = GERAEUSCHE.firstOrNull { it.schluessel == s }

    fun erzeuge(schluessel: String): ShortArray = when (schluessel) {
        "applaus" -> applaus()
        "hupe" -> hupe()
        "trommel" -> trommel()
        "pups" -> pups()
        "tusch" -> tusch()
        "klingel" -> klingel()
        "piep" -> piep()
        "wusch" -> wusch()
        "pling" -> pling()
        "anruf" -> anrufTon()
        else -> ShortArray(0)
    }

    /** Spielt einen Ton ab. alarm = über den Wecker-Ton, also auch bei lautlosem Handy */
    fun spiele(ton: ShortArray, alarm: Boolean = false) {
        if (ton.isEmpty()) return
        Thread {
            try {
                val attr = AudioAttributes.Builder()
                    .setUsage(if (alarm) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                val format = AudioFormat.Builder().setSampleRate(RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
                val spur = AudioTrack.Builder().setAudioAttributes(attr).setAudioFormat(format)
                    .setBufferSizeInBytes(ton.size * 2).setTransferMode(AudioTrack.MODE_STATIC).build()
                spur.write(ton, 0, ton.size)
                spur.play()
                Thread.sleep(ton.size * 1000L / RATE + 200)
                spur.release()
            } catch (_: Exception) {}
        }.start()
    }

    fun spiele(schluessel: String, alarm: Boolean = false) = spiele(erzeuge(schluessel), alarm)

    /** Kurzes „Wusch“ beim Abschicken */
    private fun wusch(): ShortArray {
        val f = leer(0.28)
        val r = Random(11)
        var tief = 0f
        for (i in f.indices) {
            val t = i / f.size.toFloat()
            val a = 0.05f + 0.6f * t // Filter öffnet sich: rauscht nach oben
            tief += a * ((r.nextFloat() * 2 - 1) - tief)
            f[i] = tief * sin(PI * t).toFloat()
        }
        return fertig(f, 0.35f)
    }

    /** Leises „Pling“, wenn die Nachricht angekommen ist */
    private fun pling(): ShortArray {
        val f = leer(0.3)
        for (i in f.indices) {
            val t = i.toDouble() / RATE
            f[i] = (sin(2 * PI * 1568 * t) + 0.3 * sin(2 * PI * 3136 * t)).toFloat() * exp(-t * 14).toFloat()
        }
        return fertig(f, 0.3f)
    }

    /** Klingelton für den Videoanruf (ein Durchgang, wird wiederholt) */
    private fun anrufTon(): ShortArray {
        val f = leer(1.2)
        for (i in f.indices) {
            val t = i.toDouble() / RATE
            val an = (t < 0.4) || (t in 0.5..0.9)
            if (an) f[i] = (sin(2 * PI * 880 * t) * 0.6 + sin(2 * PI * 1320 * t) * 0.4).toFloat() *
                (if ((t * 20).toInt() % 2 == 0) 1f else 0.6f)
        }
        return fertig(f, 0.8f)
    }

    // ---------- Bausteine ----------

    private fun leer(sek: Double) = FloatArray((sek * RATE).toInt())

    private fun fertig(f: FloatArray, laut: Float = 0.9f): ShortArray {
        var max = 0.0001f
        f.forEach { if (abs(it) > max) max = abs(it) }
        val g = laut / max
        return ShortArray(f.size) { (f[it] * g * 32767).toInt().coerceIn(-32767, 32767).toShort() }
    }

    private fun saege(phase: Double) = (2 * (phase - Math.floor(phase + 0.5))).toFloat()
    private fun rechteck(phase: Double) = if ((phase % 1.0) < 0.5) 1f else -1f

    private fun applaus(): ShortArray {
        val f = leer(2.6)
        val r = Random(7)
        repeat(420) {
            val start = (r.nextDouble().let { x -> x * x * 0.3 + x * 0.7 } * (f.size - 800)).toInt()
            val laenge = 250 + r.nextInt(250)
            val st = 0.4f + r.nextFloat()
            for (i in 0 until laenge) {
                f[start + i] += (r.nextFloat() * 2 - 1) * st * exp(-i / 60f)
            }
        }
        for (i in f.indices) { // ein- und ausblenden
            val t = i / f.size.toFloat()
            f[i] *= minOf(1f, t * 8) * minOf(1f, (1 - t) * 4)
        }
        return fertig(f)
    }

    private fun hupe(): ShortArray {
        val f = leer(1.0)
        fun stoss(von: Double, bis: Double) {
            for (i in (von * RATE).toInt() until (bis * RATE).toInt()) {
                val t = i.toDouble() / RATE
                val s = rechteck(t * 415) * 0.5f + rechteck(t * 523) * 0.5f
                val env = minOf(1.0, (t - von) * 60, (bis - t) * 60).toFloat()
                f[i] += s * env
            }
        }
        stoss(0.0, 0.3); stoss(0.42, 0.95)
        return fertig(f, 0.7f)
    }

    private fun trommel(): ShortArray {
        val f = leer(2.8)
        val r = Random(3)
        var t = 0.0
        var abstand = 0.07
        while (t < 1.7) {
            val start = (t * RATE).toInt()
            for (i in 0 until 1200) {
                if (start + i >= f.size) break
                val ton = sin(2 * PI * 180 * i / RATE).toFloat() * 0.5f
                f[start + i] += ((r.nextFloat() * 2 - 1) * 0.6f + ton) * exp(-i / 250f) * (0.5f + t.toFloat() / 3)
            }
            t += abstand
            abstand = maxOf(0.035, abstand * 0.97)
        }
        // Becken zum Schluss
        val start = (1.75 * RATE).toInt()
        for (i in 0 until f.size - start) {
            f[start + i] += (r.nextFloat() * 2 - 1) * 1.4f * exp(-i / 4500f) +
                sin(2 * PI * 70 * i / RATE).toFloat() * exp(-i / 1500f) * 1.5f
        }
        return fertig(f)
    }

    private fun pups(): ShortArray {
        val f = leer(1.1)
        val r = Random(11)
        var phase = 0.0
        var frequenz = 95.0
        for (i in f.indices) {
            val t = i.toDouble() / f.size
            frequenz += (r.nextDouble() - 0.5) * 6 + (90 - frequenz) * 0.002
            if (t > 0.7) frequenz -= 0.02
            phase += frequenz.coerceIn(45.0, 160.0) / RATE
            val env = (minOf(1.0, t * 25) * (1 - t).let { it * it }).toFloat()
            val flattern = (0.7 + 0.3 * sin(2 * PI * 18 * i / RATE)).toFloat()
            f[i] = (saege(phase) * 0.8f + (r.nextFloat() * 2 - 1) * 0.25f) * env * flattern
        }
        return fertig(f)
    }

    private fun blech(f: FloatArray, von: Double, bis: Double, toene: List<Double>) {
        for (i in (von * RATE).toInt() until minOf(f.size, (bis * RATE).toInt())) {
            val t = i.toDouble() / RATE
            val vib = 1 + 0.006 * sin(2 * PI * 5.5 * t)
            var s = 0f
            toene.forEach { hz -> s += saege(t * hz * vib) * 0.6f + sin(2 * PI * hz * vib * t).toFloat() * 0.4f }
            val env = minOf(1.0, (t - von) * 30, (bis - t) * 8).toFloat()
            f[i] += s * env
        }
    }

    private fun tusch(): ShortArray {
        val f = leer(1.4)
        blech(f, 0.0, 0.16, listOf(523.25, 659.25, 783.99))
        blech(f, 0.2, 1.35, listOf(659.25, 783.99, 1046.5))
        return fertig(f, 0.8f)
    }

    private fun glocke(f: FloatArray, von: Double, hz: Double) {
        val start = (von * RATE).toInt()
        for (i in 0 until f.size - start) {
            val t = i.toDouble() / RATE
            val s = sin(2 * PI * hz * t) + 0.5 * sin(2 * PI * hz * 2.76 * t) * exp(-t * 6) + 0.3 * sin(2 * PI * hz * 5.4 * t) * exp(-t * 10)
            f[start + i] += (s * exp(-t * 2.2)).toFloat()
        }
    }

    private fun klingel(): ShortArray {
        val f = leer(3.2)
        glocke(f, 0.0, 1318.5); glocke(f, 0.45, 1046.5)
        glocke(f, 1.3, 1318.5); glocke(f, 1.75, 1046.5)
        return fertig(f)
    }

    /** Roger-Piep am Ende eines Funkspruchs */
    fun piep(): ShortArray {
        val f = leer(0.22)
        for (i in f.indices) {
            val t = i.toDouble() / RATE
            val hz = if (t < 0.1) 1200.0 else 1600.0
            f[i] = (sin(2 * PI * hz * t) * minOf(1.0, (0.22 - t) * 80, t * 400)).toFloat()
        }
        return fertig(f, 0.5f)
    }
}

// ---------------- Stimmen-Filter ----------------

data class StimmenArt(val schluessel: String, val emoji: String, val name: String)

val STIMMEN = listOf(
    StimmenArt("normal", "🙂", "Normal"),
    StimmenArt("roboter", "🤖", "Roboter"),
    StimmenArt("piepsig", "🐭", "Piepsig"),
    StimmenArt("monster", "👹", "Monster"),
    StimmenArt("halle", "🏟", "Halle"),
)

fun stimmeName(s: String) = STIMMEN.firstOrNull { it.schluessel == s }?.name ?: "Normal"

/** Verändert die Stimme live, Stück für Stück */
class Stimme(private val art: String) {
    private var n = 0L
    private val hoehe = when (art) {
        "piepsig" -> Tonhoehe(1.65f)
        "monster" -> Tonhoehe(0.62f)
        else -> null
    }
    private val hall = if (art == "halle") FloatArray(RATE) else null
    private var hallPos = 0

    fun verarbeite(ton: ShortArray, anzahl: Int) {
        if (art == "normal") return
        for (i in 0 until anzahl) {
            var x = ton[i] / 32768f
            when (art) {
                "roboter" -> {
                    val mod = sin(2 * PI * 70 * n / RATE).toFloat()
                    x = x * mod * 1.6f
                }
                "piepsig", "monster" -> x = hoehe!!.schritt(x) * if (art == "monster") 1.3f else 1f
                "halle" -> {
                    val h = hall!!
                    fun alt(d: Int) = h[(hallPos - d + h.size) % h.size]
                    val y = x + 0.45f * alt(1900) + 0.3f * alt(3100) + 0.2f * alt(4700)
                    h[hallPos] = x + 0.35f * alt(1900)
                    hallPos = (hallPos + 1) % h.size
                    x = y * 0.8f
                }
            }
            n++
            ton[i] = (x * 32767).toInt().coerceIn(-32767, 32767).toShort()
        }
    }
}

/** Macht die Stimme höher oder tiefer, ohne sie schneller zu machen */
class Tonhoehe(private val faktor: Float) {
    private val groesse = 4096
    private val puffer = FloatArray(groesse)
    private var schreib = 0
    private val fenster = 1100f
    private var phase = 0f

    fun schritt(x: Float): Float {
        puffer[schreib] = x
        phase -= (faktor - 1f)
        while (phase < 0) phase += fenster
        while (phase >= fenster) phase -= fenster
        val d1 = phase
        var d2 = phase + fenster / 2
        if (d2 >= fenster) d2 -= fenster
        val g1 = sin(PI * d1 / fenster).toFloat()
        val g2 = sin(PI * d2 / fenster).toFloat()
        val y = lies(schreib - d1) * g1 + lies(schreib - d2) * g2
        schreib = (schreib + 1) % groesse
        return y * 0.75f
    }

    private fun lies(pos: Float): Float {
        var p = pos
        while (p < 0) p += groesse
        val i = p.toInt() % groesse
        val bruch = p - p.toInt()
        val a = puffer[i]
        val b = puffer[(i + 1) % groesse]
        return a + (b - a) * bruch
    }
}

// ---------------- WAV-Dateien für Sprachnachrichten ----------------

object Wav {
    fun schreibe(datei: File, ton: ShortArray) {
        RandomAccessFile(datei, "rw").use { f ->
            f.setLength(0)
            val daten = ton.size * 2
            fun i32(v: Int) { f.write(v and 0xff); f.write(v shr 8 and 0xff); f.write(v shr 16 and 0xff); f.write(v shr 24 and 0xff) }
            fun i16(v: Int) { f.write(v and 0xff); f.write(v shr 8 and 0xff) }
            f.writeBytes("RIFF"); i32(36 + daten); f.writeBytes("WAVE")
            f.writeBytes("fmt "); i32(16); i16(1); i16(1); i32(RATE); i32(RATE * 2); i16(2); i16(16)
            f.writeBytes("data"); i32(daten)
            val b = ByteArray(daten)
            for (i in ton.indices) { b[i * 2] = (ton[i].toInt() and 0xff).toByte(); b[i * 2 + 1] = (ton[i].toInt() shr 8).toByte() }
            f.write(b)
        }
    }

    /** Länge in Sekunden */
    fun dauer(datei: File): Int = ((datei.length() - 44).coerceAtLeast(0) / (RATE * 2)).toInt()
}
