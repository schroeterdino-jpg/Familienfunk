package de.familienfunk.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress

const val PORT_ANRUF = 47113

enum class AnrufPhase { KLINGELT, WAEHLT, LAEUFT }

data class AnrufStand(val person: String, val name: String, val phase: AnrufPhase, val seit: Long = System.currentTimeMillis())

/**
 * Videoanruf zu zweit, direkt von Handy zu Handy im WLAN.
 * Absprache (anrufen, annehmen, auflegen) läuft über die normalen Ereignisse,
 * Bild und Ton über UDP: 'F','V', Art (0 = Ton, 1 = Bild), Drehung/90, dann Daten.
 */
object Anruf {
    val stand = MutableStateFlow<AnrufStand?>(null)
    val bild = MutableStateFlow<Bitmap?>(null)
    val stumm = MutableStateFlow(false)

    @Volatile private var socket: DatagramSocket? = null
    @Volatile private var ziel: InetAddress? = null
    @Volatile private var zuletzt = 0L
    @Volatile private var letztesBild = 0L
    private var vorherModus = AudioManager.MODE_NORMAL
    private val ctx get() = Zentrale.ctx

    // ---------- Absprache ----------

    /** Ruft jemanden an. false, wenn die Person nicht im WLAN ist oder schon ein Anruf läuft. */
    fun anrufen(personId: String): Boolean {
        if (stand.value != null) return false
        val p = Zentrale.person(personId)?.takeIf { it.daheim() } ?: return false
        stand.value = AnrufStand(p.id, p.name, AnrufPhase.WAEHLT)
        Zentrale.sendeEreignis(p.id, "anruf", "start")
        Thread {
            Thread.sleep(30_000)
            val s = stand.value
            if (s != null && s.person == p.id && s.phase == AnrufPhase.WAEHLT) {
                Zentrale.sendeEreignis(p.id, "anruf", "ende")
                Zentrale.info(p.id, "${p.name} ist nicht rangegangen")
                aufraeumen()
            }
        }.start()
        return true
    }

    fun ereignis(e: Ereignis) {
        val s = stand.value
        when (e.text) {
            "start" -> {
                if (s != null) { Zentrale.sendeEreignis(e.von, "anruf", "besetzt"); return }
                stand.value = AnrufStand(e.von, e.vonName, AnrufPhase.KLINGELT)
                Hinweise.anruf(ctx, e.vonName)
                try {
                    ctx.startActivity(Intent(ctx, AnrufActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) {}
                klingeln(e.von, e.vonName)
            }
            "ja" -> if (s?.person == e.von && s.phase == AnrufPhase.WAEHLT) starteMedien(e.von)
            "nein", "besetzt" -> if (s?.person == e.von) {
                Zentrale.info(e.von, if (e.text == "besetzt") "${e.vonName} telefoniert gerade" else "${e.vonName} hat abgelehnt")
                aufraeumen()
            }
            "ende" -> if (s?.person == e.von) {
                if (s.phase == AnrufPhase.KLINGELT) Zentrale.info(e.von, "Verpasster Videoanruf von ${e.vonName}")
                aufraeumen()
            }
        }
    }

    private fun klingeln(von: String, name: String) {
        Thread {
            val ton = Klang.erzeuge("anruf")
            val start = System.currentTimeMillis()
            while (stand.value?.let { it.person == von && it.phase == AnrufPhase.KLINGELT } == true) {
                if (System.currentTimeMillis() - start > 30_000) {
                    Zentrale.info(von, "Verpasster Videoanruf von $name")
                    aufraeumen(); break
                }
                Klang.spiele(ton, alarm = true)
                Hinweise.ruetteln(ctx, false)
                Thread.sleep(2200)
            }
        }.start()
    }

    fun annehmen() {
        val s = stand.value ?: return
        if (s.phase != AnrufPhase.KLINGELT) return
        Zentrale.sendeEreignis(s.person, "anruf", "ja")
        starteMedien(s.person)
    }

    fun auflegen() {
        val s = stand.value ?: return
        Zentrale.sendeEreignis(s.person, "anruf", if (s.phase == AnrufPhase.KLINGELT) "nein" else "ende")
        if (s.phase == AnrufPhase.LAEUFT) {
            val min = (System.currentTimeMillis() - s.seit) / 60_000
            Zentrale.info(s.person, "Videoanruf beendet ($min Min.)")
        }
        aufraeumen()
    }

    private fun aufraeumen() {
        stand.value = null
        Hinweise.anrufWeg(ctx)
        ziel = null
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        bild.value = null
        stumm.value = false
        try {
            val am = ctx.getSystemService(AudioManager::class.java)
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = false
            am.mode = vorherModus
        } catch (_: Exception) {}
    }

    // ---------- Bild und Ton ----------

    private fun starteMedien(personId: String) {
        val p = Zentrale.person(personId) ?: run { aufraeumen(); return }
        val adresse = try { InetAddress.getByName(p.ip) } catch (_: Exception) { null } ?: run { aufraeumen(); return }
        val s = try {
            DatagramSocket(null).apply { reuseAddress = true; soTimeout = 1000; bind(InetSocketAddress(PORT_ANRUF)) }
        } catch (_: Exception) { aufraeumen(); return }
        socket = s
        ziel = adresse
        zuletzt = System.currentTimeMillis()
        stand.value = AnrufStand(p.id, p.name, AnrufPhase.LAEUFT)
        Hinweise.anrufWeg(ctx)
        try {
            val am = ctx.getSystemService(AudioManager::class.java)
            vorherModus = am.mode
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = true
        } catch (_: Exception) {}
        Thread({ empfangen(s, adresse) }, "anruf-ein").start()
        Thread({ sprechen(s, adresse) }, "anruf-ton").start()
    }

    private fun empfangen(s: DatagramSocket, von: InetAddress) {
        val min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val spur = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                )
                .setBufferSizeInBytes(maxOf(min, 640 * 6)).setTransferMode(AudioTrack.MODE_STREAM).build()
        } catch (_: Exception) { null }
        spur?.play()
        val puffer = ByteArray(65_536)
        val paket = DatagramPacket(puffer, puffer.size)
        while (socket === s) {
            try {
                paket.length = puffer.size
                s.receive(paket)
            } catch (_: java.net.SocketTimeoutException) {
                if (System.currentTimeMillis() - zuletzt > 15_000) {
                    if (socket === s) { Zentrale.info(stand.value?.person ?: "", "Verbindung abgerissen"); auflegen() }
                    break
                }
                continue
            } catch (_: Exception) { break }
            if (paket.address != von || paket.length < 4 || puffer[0] != 'F'.code.toByte() || puffer[1] != 'V'.code.toByte()) continue
            zuletzt = System.currentTimeMillis()
            when (puffer[2].toInt()) {
                0 -> spur?.write(puffer, 4, paket.length - 4)
                1 -> {
                    val roh = BitmapFactory.decodeByteArray(puffer, 4, paket.length - 4) ?: continue
                    val grad = puffer[3] * 90
                    bild.value = if (grad == 0) roh
                    else Bitmap.createBitmap(roh, 0, 0, roh.width, roh.height, Matrix().apply { postRotate(grad.toFloat()) }, true)
                }
            }
        }
        try { spur?.stop(); spur?.release() } catch (_: Exception) {}
    }

    @SuppressLint("MissingPermission")
    private fun sprechen(s: DatagramSocket, zu: InetAddress) {
        val stueck = 640 // 20 ms
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val auf = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, stueck * 4),
            ).takeIf { it.state == AudioRecord.STATE_INITIALIZED }
        } catch (_: Exception) { null } ?: return
        val echo = if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(auf.audioSessionId)?.apply { enabled = true } else null
        val rauschen = if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(auf.audioSessionId)?.apply { enabled = true } else null
        val daten = ByteArray(4 + stueck)
        daten[0] = 'F'.code.toByte(); daten[1] = 'V'.code.toByte(); daten[2] = 0
        try {
            auf.startRecording()
            while (socket === s) {
                val n = auf.read(daten, 4, stueck)
                if (n <= 0) continue
                if (stumm.value) continue
                try { s.send(DatagramPacket(daten, 4 + n, zu, PORT_ANRUF)) } catch (_: Exception) {}
            }
        } finally {
            try { auf.stop() } catch (_: Exception) {}
            auf.release(); echo?.release(); rauschen?.release()
        }
    }

    /** Ein Kamerabild verschicken – höchstens etwa 12 pro Sekunde */
    fun sendeBild(b: Bitmap, drehung: Int) {
        val s = socket ?: return
        val zu = ziel ?: return
        val jetzt = System.currentTimeMillis()
        if (jetzt - letztesBild < 80) return
        letztesBild = jetzt
        val aus = ByteArrayOutputStream(16_000)
        aus.write('F'.code); aus.write('V'.code); aus.write(1); aus.write((drehung / 90) and 3)
        b.compress(Bitmap.CompressFormat.JPEG, 50, aus)
        val d = aus.toByteArray()
        if (d.size > 60_000) return
        try { s.send(DatagramPacket(d, d.size, zu, PORT_ANRUF)) } catch (_: Exception) {}
    }

    fun laeuft() = stand.value?.phase == AnrufPhase.LAEUFT
}
