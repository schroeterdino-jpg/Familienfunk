package de.familienfunk.app

import android.content.Context
import android.net.wifi.WifiManager
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors

/**
 * Alles, was übers WLAN geht – ohne Internet und ohne Server:
 * - Lebenszeichen: jedes Handy ruft alle 3 Sekunden „ich bin da“ ins WLAN
 * - Nachrichten: direkt von Handy zu Handy
 */
class Netz {
    val arbeit = Executors.newFixedThreadPool(4)
    private var mehrfachSperre: WifiManager.MulticastLock? = null

    fun starte() {
        val wifi = Zentrale.ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        mehrfachSperre = wifi.createMulticastLock("familienfunk").apply {
            setReferenceCounted(false); acquire()
        }
        faden("signal-senden") { signalSenden(wifi) }
        faden("signal-hoeren") { signalHoeren() }
        faden("post") { postfach() }
    }

    private fun faden(name: String, block: () -> Unit) =
        Thread({
            while (true) {
                try { block() } catch (e: Exception) { Thread.sleep(2000) }
            }
        }, name).apply { isDaemon = true; start() }

    private fun rundrufAdressen(wifi: WifiManager): List<InetAddress> {
        val liste = mutableListOf(InetAddress.getByName("255.255.255.255"))
        try {
            @Suppress("DEPRECATION")
            val d = wifi.dhcpInfo
            if (d != null && d.ipAddress != 0) {
                val b = (d.ipAddress and d.netmask) or d.netmask.inv()
                val bytes = ByteArray(4) { i -> (b shr (i * 8) and 0xff).toByte() }
                liste.add(InetAddress.getByAddress(bytes))
            }
        } catch (_: Exception) {}
        return liste
    }

    private fun signalSenden(wifi: WifiManager) {
        DatagramSocket().use { s ->
            s.broadcast = true
            var runde = 0
            while (true) {
                val daten = Protokoll.signal(
                    Zentrale.meineId, Zentrale.meinName.value, Zentrale.meineFarbe,
                    Zentrale.laune.value, Zentrale.meinBild.value,
                )
                    .toByteArray()
                for (a in rundrufAdressen(wifi)) {
                    try { s.send(DatagramPacket(daten, daten.size, a, PORT_SIGNAL)) } catch (_: Exception) {}
                }
                // Alle 9 Sekunden nachsehen, ob Nachrichten auf jemanden warten
                if (++runde % 3 == 0) Zentrale.nachholen()
                Thread.sleep(3000)
            }
        }
    }

    private fun signalHoeren() {
        DatagramSocket(null).use { s ->
            s.reuseAddress = true
            s.broadcast = true
            s.bind(InetSocketAddress(PORT_SIGNAL))
            val puffer = ByteArray(2048)
            while (true) {
                val p = DatagramPacket(puffer, puffer.size)
                s.receive(p)
                val text = String(p.data, 0, p.length)
                val person = Protokoll.leseSignal(text, p.address.hostAddress ?: "", System.currentTimeMillis())
                if (person != null) Zentrale.personGesehen(person)
            }
        }
    }

    /** Wartet auf Nachrichten anderer Handys */
    private fun postfach() {
        ServerSocket().use { server ->
            server.reuseAddress = true
            server.bind(InetSocketAddress(PORT_NACHRICHT))
            while (true) {
                val s = server.accept()
                arbeit.execute { empfange(s) }
            }
        }
    }

    private fun empfange(s: Socket) {
        s.use {
            it.soTimeout = 30_000
            val leser = BufferedReader(InputStreamReader(it.getInputStream(), Charsets.UTF_8))
            val zeile = leser.readLine() ?: return
            Zentrale.post(zeile)
            val w = OutputStreamWriter(it.getOutputStream(), Charsets.UTF_8)
            // Auch Unlesbares bestätigen, sonst versucht es der Absender ewig
            w.write("OK\n"); w.flush()
        }
    }

    /** Schickt eine Nachricht an ein Handy. true = angekommen */
    fun sende(ip: String, inhalt: String): Boolean = try {
        Socket().use { s ->
            s.connect(InetSocketAddress(ip, PORT_NACHRICHT), 3000)
            s.soTimeout = 30_000
            val w = OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8)
            w.write(inhalt); w.write("\n"); w.flush()
            val antwort = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8)).readLine()
            antwort == "OK"
        }
    } catch (e: Exception) { false }
}
