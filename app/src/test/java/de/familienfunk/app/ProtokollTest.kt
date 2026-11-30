package de.familienfunk.app

import org.junit.Assert.*
import org.junit.Test

class ProtokollTest {

    @Test fun signalHinUndZurueck() {
        val p = Protokoll.leseSignal(Protokoll.signal("abc123", "Dino", 3), "192.168.0.5", 1000)!!
        assertEquals("abc123", p.id); assertEquals("Dino", p.name); assertEquals(3, p.farbe)
        assertEquals("192.168.0.5", p.ip)
        assertTrue(p.daheim(5000)); assertFalse(p.daheim(20_000))
    }

    @Test fun fremdeSignaleWerdenIgnoriert() {
        assertNull(Protokoll.leseSignal("hallo", "1.2.3.4", 0))
        assertNull(Protokoll.leseSignal("{\"id\":\"x\"}", "1.2.3.4", 0))
    }

    @Test fun gruppennachrichtLandetImFamilienChat() {
        val n = Nachricht("m1", FAMILIE, "ich", "Dino", "text", "Essen ist fertig!", 5, meine = true)
        val e = Protokoll.entpacke(Protokoll.verpacke(n, true, null))!!
        assertEquals(FAMILIE, e.nachricht.chat)
        assertEquals("Essen ist fertig!", e.nachricht.text)
        assertFalse(e.nachricht.meine)
    }

    @Test fun einzelnachrichtLandetBeimAbsender() {
        val n = Nachricht("m2", "empfaenger", "absender", "Dino", "foto", "", 5, meine = true)
        val e = Protokoll.entpacke(Protokoll.verpacke(n, false, "QUJD"))!!
        assertEquals("absender", e.nachricht.chat)
        assertEquals("QUJD", e.daten)
    }

    @Test fun unbekannteArtWirdAbgelehnt() {
        val n = Nachricht("m3", FAMILIE, "a", "A", "virus", "", 5)
        assertNull(Protokoll.entpacke(Protokoll.verpacke(n, true, null)))
        assertNull(Protokoll.entpacke("kein json"))
    }

    @Test fun speichernUndLaden() {
        val n = Nachricht("m4", "x", "y", "Y", "emoji", "😂", 9, "/a/b.jpg", true, true)
        assertEquals(n, Protokoll.nachrichtAusJson(Protokoll.nachrichtZuJson(n)))
    }

    @Test fun funkPaket() {
        val ton = ByteArray(640) { it.toByte() }
        val p = Protokoll.funkPaket(1, "abcdefghijkl", ton, 640)
        val k = Protokoll.leseFunkKopf(p, p.size)!!
        assertEquals(1, k.art); assertEquals("abcdefgh", k.absender)
        assertEquals(ton[5], p[Protokoll.KOPF + 5])
        assertNull(Protokoll.leseFunkKopf(ByteArray(20), 20))
    }
}
