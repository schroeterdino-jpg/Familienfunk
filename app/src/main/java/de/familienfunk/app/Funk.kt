package de.familienfunk.app

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress

/**
 * Das Walkie-Talkie: Sprache geht live in kleinen Stücken (20 ms)
 * direkt an alle Handys, die gerade zuhause sind.
 */
class Funk {
    private val rate = 16_000
    private val stueck = 640 // 20 ms Ton (320 Werte à 2 Byte)

    @Volatile private var sprichtGerade = false
    private var sender: Thread? = null

    private class Spieler(val spur: AudioTrack, val name: String, val durchsage: Boolean) {
        @Volatile var zuletzt = System.currentTimeMillis()
    }
    private val spieler = mutableMapOf<String, Spieler>()

    fun starte() {
        Thread({ while (true) try { hoeren() } catch (e: Exception) { Thread.sleep(2000) } }, "funk-hoeren")
            .apply { isDaemon = true; start() }
        Thread({ while (true) try { aufraeumen() } catch (e: Exception) { Thread.sleep(500) } }, "funk-aufraeumen")
            .apply { isDaemon = true; start() }
    }

    private fun hoeren() {
        DatagramSocket(null).use { s ->
            s.reuseAddress = true
            s.bind(InetSocketAddress(PORT_FUNK))
            val puffer = ByteArray(4096)
            while (true) {
                val p = DatagramPacket(puffer, puffer.size)
                s.receive(p)
                val kopf = Protokoll.leseFunkKopf(p.data, p.length) ?: continue
                val durchsage = kopf.art == 1
                val sp = synchronized(spieler) {
                    spieler.getOrPut(kopf.absender) {
                        val name = Zentrale.personZurKennung(kopf.absender)?.name ?: "Jemand"
                        Zentrale.funkBeginnt(name, durchsage)
                        Spieler(neueSpur(durchsage), name, durchsage)
                    }
                }
                sp.zuletzt = System.currentTimeMillis()
                sp.spur.write(p.data, Protokoll.KOPF, p.length - Protokoll.KOPF)
            }
        }
    }

    private fun neueSpur(durchsage: Boolean): AudioTrack {
        val attr = AudioAttributes.Builder()
            // Durchsagen laufen über den Wecker-Ton: auch bei lautlosem Handy hörbar
            .setUsage(if (durchsage) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val format = AudioFormat.Builder()
            .setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        return AudioTrack.Builder()
            .setAudioAttributes(attr).setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(min * 4, stueck * 10))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build().apply { play() }
    }

    /** Wer seit 0,8 Sekunden nichts mehr geschickt hat, ist fertig */
    private fun aufraeumen() {
        Thread.sleep(200)
        val fertig = synchronized(spieler) {
            val jetzt = System.currentTimeMillis()
            val alt = spieler.filter { jetzt - it.value.zuletzt > 800 }
            alt.keys.forEach { spieler.remove(it) }
            alt.values.toList()
        }
        fertig.forEach { try { it.spur.stop(); it.spur.release() } catch (_: Exception) {} }
        val leer = synchronized(spieler) { spieler.isEmpty() }
        if (fertig.isNotEmpty() && leer) Zentrale.funkEndet()
    }

    /** Knopf gedrückt: los geht’s. durchsage = an alle, auch lautlose Handys */
    @SuppressLint("MissingPermission")
    fun sprechen(durchsage: Boolean): Boolean {
        if (sprichtGerade) return true
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val aufnahme = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION, rate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, stueck * 4),
            ).takeIf { it.state == AudioRecord.STATE_INITIALIZED }
        } catch (e: Exception) { null } ?: return false
        sprichtGerade = true
        val stimme = Stimme(Zentrale.stimme.value)
        val mitPiep = Zentrale.piep.value
        val art = if (durchsage) 1 else 0
        sender = Thread({
            val s = DatagramSocket()
            val werte = ShortArray(stueck / 2)
            val ton = ByteArray(stueck)
            var ziele = listOf<InetAddress>()
            var zieleStand = 0L
            fun schicke(n: Int) {
                for (i in 0 until n) {
                    ton[i * 2] = (werte[i].toInt() and 0xff).toByte()
                    ton[i * 2 + 1] = (werte[i].toInt() shr 8).toByte()
                }
                val jetzt = System.currentTimeMillis()
                if (jetzt - zieleStand > 1000) {
                    ziele = Zentrale.daheim().mapNotNull { p ->
                        try { InetAddress.getByName(p.ip) } catch (_: Exception) { null }
                    }
                    zieleStand = jetzt
                }
                val paket = Protokoll.funkPaket(art, Zentrale.meineId, ton, n * 2)
                for (z in ziele) {
                    try { s.send(DatagramPacket(paket, paket.size, z, PORT_FUNK)) } catch (_: Exception) {}
                }
            }
            try {
                aufnahme.startRecording()
                while (sprichtGerade) {
                    val n = aufnahme.read(werte, 0, werte.size)
                    if (n <= 0) continue
                    stimme.verarbeite(werte, n)
                    schicke(n)
                }
                try { aufnahme.stop() } catch (_: Exception) {}
                // Roger-Piep wie beim echten Funkgerät
                if (mitPiep) {
                    val p = Klang.piep()
                    Klang.spiele(p)
                    var pos = 0
                    while (pos < p.size) {
                        val n = minOf(werte.size, p.size - pos)
                        System.arraycopy(p, pos, werte, 0, n)
                        schicke(n)
                        pos += n
                        Thread.sleep(20)
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { aufnahme.stop() } catch (_: Exception) {}
                aufnahme.release()
                s.close()
            }
        }, "funk-senden").apply { start() }
        return true
    }

    fun loslassen() {
        sprichtGerade = false
        sender = null
    }
}

/** Sprachnachricht für den Chat: aufnehmen, solange der Knopf gedrückt ist */
class Sprachaufnahme(private val stimmeArt: String) {
    @Volatile private var laeuft = false
    private val gesammelt = java.io.ByteArrayOutputStream()
    private var faden: Thread? = null

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val aufnahme = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 4096),
            ).takeIf { it.state == AudioRecord.STATE_INITIALIZED }
        } catch (e: Exception) { null } ?: return false
        laeuft = true
        val stimme = Stimme(stimmeArt)
        faden = Thread {
            val werte = ShortArray(320)
            val bytes = ByteArray(640)
            try {
                aufnahme.startRecording()
                while (laeuft && gesammelt.size() < RATE * 2 * 120) { // höchstens 2 Minuten
                    val n = aufnahme.read(werte, 0, werte.size)
                    if (n <= 0) continue
                    stimme.verarbeite(werte, n)
                    for (i in 0 until n) {
                        bytes[i * 2] = (werte[i].toInt() and 0xff).toByte()
                        bytes[i * 2 + 1] = (werte[i].toInt() shr 8).toByte()
                    }
                    synchronized(gesammelt) { gesammelt.write(bytes, 0, n * 2) }
                }
            } catch (_: Exception) {
            } finally {
                try { aufnahme.stop() } catch (_: Exception) {}
                aufnahme.release()
            }
        }.apply { start() }
        return true
    }

    /** Fertig: gibt den Ton zurück (leer, wenn zu kurz) */
    fun stopp(): ShortArray {
        laeuft = false
        faden?.join(1500)
        val b = synchronized(gesammelt) { gesammelt.toByteArray() }
        if (b.size < RATE) return ShortArray(0) // unter einer halben Sekunde
        return ShortArray(b.size / 2) { ((b[it * 2].toInt() and 0xff) or (b[it * 2 + 1].toInt() shl 8)).toShort() }
    }
}
