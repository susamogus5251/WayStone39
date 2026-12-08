package com.example

import com.example.ai.WayStoneAiService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LabelParserOfflineTest {

    private val aiService = WayStoneAiService()

    @Test
    fun `explicit sender above recipient is completely ignored`() {
        val raw = """
            MITTENTE:
            Amazon EU S.a.r.l.
            Strada 5
            20089 Rozzano MI
            Tel: 02 99887766
            Presso Magazzino Nord
            DESTINATARIO:
            Giulia Bianchi
            Via Giuseppe Garibaldi 42
            10122 Torino TO
            Tel: 347 1234567
            Citofono Bianchi, Scala B, Piano 3
            8800112233445
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertEquals("Via Giuseppe Garibaldi 42, 10122 Torino TO", res.address)
        assertEquals("Giulia Bianchi", res.recipientName)
        assertEquals("347 1234567", res.phoneNumber)
        assertEquals("Citofono Bianchi, Scala B, Piano 3", res.details)
        assertEquals("8800112233445", res.code39)
        assertFalse(res.address.contains("Rozzano"))
        assertFalse(res.details.contains("Magazzino"))
    }

    @Test
    fun `explicit sender below recipient is ignored`() {
        val raw = """
            DESTINATARIO:
            Elena Neri
            Piazza San Marco 10
            30124 Venezia VE
            349 1122334

            MITTENTE:
            Studio Moda Srl
            Via Montenapoleone 8
            20121 Milano MI
            02 77889900
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertEquals("Piazza San Marco 10, 30124 Venezia VE", res.address)
        assertEquals("Elena Neri", res.recipientName)
        assertEquals("349 1122334", res.phoneNumber)
    }

    @Test
    fun `sender with header and unlabelled recipient picks recipient`() {
        val raw = """
            DA: Rossi Logistica
            Via Torino 5
            10100 Torino TO
            011 5556667
            Marco Verdi
            Corso Vittorio Emanuele 88
            10121 Torino TO
            338 9988776
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertEquals("Corso Vittorio Emanuele 88, 10121 Torino TO", res.address)
        assertEquals("Marco Verdi", res.recipientName)
        assertEquals("338 9988776", res.phoneNumber)
    }

    @Test
    fun `cropped out sender header still ignores top warehouse block and picks recipient`() {
        val raw = """
            Logistica Rapida S.r.l.
            Via dell'Industria 15
            20090 Assago MI
            02 44556677

            Chiara Esposito
            Via Toledo 120
            80134 Napoli NA
            348 7654321
            Piano 2, int. 4
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertEquals("Via Toledo 120, 80134 Napoli NA", res.address)
        assertEquals("Chiara Esposito", res.recipientName)
        assertEquals("348 7654321", res.phoneNumber)
        assertEquals("Piano 2, int. 4", res.details)
    }

    @Test
    fun `partial sender without cap still switches cleanly to recipient`() {
        val raw = """
            MITTENTE:
            Amazon EU Srl
            Strada 5

            Mario Rossi
            Via Roma 10
            00100 Roma RM
            333 1122334
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertEquals("Via Roma 10, 00100 Roma RM", res.address)
        assertEquals("Mario Rossi", res.recipientName)
        assertEquals("333 1122334", res.phoneNumber)
    }

    @Test
    fun `inline sender and recipient on same line keeps only recipient`() {
        val raw = "Mittente: Mario Rossi - Via Emilia 12, 40100 Bologna BO | Destinatario: Anna Galli - Viale Mazzini 30, 00195 Roma RM - Tel: 320 5544332"

        val res = aiService.parseTextOffline(raw)
        assertEquals("Viale Mazzini 30, 00195 Roma RM", res.address)
        assertEquals("Anna Galli", res.recipientName)
        assertEquals("320 5544332", res.phoneNumber)
    }

    @Test
    fun `recipient only label parses normally`() {
        val raw = """
            Luca Moretti
            Via Dante Alighieri 7
            50122 Firenze FI
            333 4455667
            Citofono Moretti
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertEquals("Via Dante Alighieri 7, 50122 Firenze FI", res.address)
        assertEquals("Luca Moretti", res.recipientName)
        assertEquals("333 4455667", res.phoneNumber)
        assertEquals("Citofono Moretti", res.details)
    }
}
