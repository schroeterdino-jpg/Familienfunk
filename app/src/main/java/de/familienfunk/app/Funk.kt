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
        sender = Thread({
            val s = DatagramSocket()
            val ton = ByteArray(stueck)
            var ziele = listOf<InetAddress>()
            var zieleStand = 0L
            try {
                aufnahme.startRecording()
                while (sprichtGerade) {
                    val n = aufnahme.read(ton, 0, stueck)
                    if (n <= 0) continue
                    val jetzt = System.currentTimeMillis()
                    if (jetzt - zieleStand > 1000) {
                        ziele = Zentrale.daheim().mapNotNull { p ->
                            try { InetAddress.getByName(p.ip) } catch (_: Exception) { null }
                        }
                        zieleStand = jetzt
                    }
                    val paket = Protokoll.funkPaket(if (durchsage) 1 else 0, Zentrale.meineId, ton, n)
                    for (z in ziele) {
                        try { s.send(DatagramPacket(paket, paket.size, z, PORT_FUNK)) } catch (_: Exception) {}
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
