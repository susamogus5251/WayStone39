package com.example

import com.example.ai.LiveBarcodeBox
import com.example.ai.LiveDetectionKind
import com.example.ai.LiveOcrLineBox
import com.example.ai.WayStoneAiService
import com.google.mlkit.vision.barcode.common.Barcode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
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

    @Test
    fun `street followed by scala and interno still links to cap and city`() {
        val raw = """
            Francesca Neri
            Via Giuseppe Garibaldi 18
            Scala B, Interno 4
            10122 Torino TO
            339 4455123
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertEquals("Via Giuseppe Garibaldi 18, 10122 Torino TO", res.address)
        assertEquals("Francesca Neri", res.recipientName)
        assertEquals("339 4455123", res.phoneNumber)
        assertEquals("Scala B, Interno 4", res.details)
    }

    @Test
    fun `sender return hub only block returns blank address instead of sender fallback`() {
        val raw = """
            Servizio Clienti Reso
            Centro Logistico Filiale Nord
            Via dell'Industria 25
            20090 Assago MI
            Tel: 800 123 456
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertEquals("", res.address)
        assertEquals("", res.phoneNumber)
    }

    @Test
    fun `postSanitizeScanResult strips courier weights dimensions fiscal codes and toll free numbers`() {
        val dirty = com.example.ai.LabelScanResult(
            code39 = "1234567890123",
            ambiguousChars = emptyList(),
            parcelType = "PACCO",
            address = "DESTINATARIO: Via Roma 5; 10121 Torino TO - Ordine #AB991",
            recipientName = "P.IVA 01234567890",
            phoneNumber = "800 123 456",
            details = "Peso: 2.4 kg • 30x20x15 cm • P.IVA 01234567890 • Citofono Rossi • Data 12/04/2026 • Bay 14",
            usedOnlineAi = true
        )

        val clean = aiService.postSanitizeScanResult(dirty)
        assertEquals("Via Roma 5, 10121 Torino TO", clean.address)
        assertEquals("", clean.recipientName)
        assertEquals("", clean.phoneNumber)
        assertEquals("Citofono Rossi", clean.details)
    }

    @Test
    fun `abbreviated street prefix keeps street and house number together with city`() {
        val raw = """
            Mario Rossi
            V. Roma 12
            10121 Torino TO
            333 1122334
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertEquals("V. Roma 12, 10121 Torino TO", res.address)
    }

    @Test
    fun `split house number line merges onto street line above cap`() {
        val raw = """
            Mario Rossi
            Via Roma
            N. 12/A
            10121 Torino TO
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertEquals("Via Roma 12/A, 10121 Torino TO", res.address)
    }

    @Test
    fun `implicit street with house number without Via prefix preserves street and town`() {
        val raw = """
            Laura Conti
            G. Garibaldi 18
            10122 Torino TO
            347 9988112
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertEquals("G. Garibaldi 18, 10122 Torino TO", res.address)
    }

    @Test
    fun `reversed cap line followed by street line preserves both road and town`() {
        val raw = """
            DESTINATARIO:
            Anna Bianchi
            10121 Torino TO
            Via Po 24
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertEquals("Via Po 24, 10121 Torino TO", res.address)
    }

    @Test
    fun `live camera framing highlights barcodes deduplicates overlapping OCR code and frames only recipient address`() {
        val barcodes = listOf(
            LiveBarcodeBox(
                rawValue = "8800112233445",
                format = Barcode.FORMAT_CODE_39,
                left = 40f,
                top = 40f,
                right = 340f,
                bottom = 120f,
                corners = listOf(40f to 40f, 340f to 40f, 340f to 120f, 40f to 120f)
            )
        )
        val ocrBlocks = listOf(
            // Overlapping OCR text for the same barcode should be deduplicated
            listOf(
                LiveOcrLineBox("8800112233445", left = 45f, top = 42f, right = 335f, bottom = 115f)
            ),
            // Sender block must never be framed as recipient destination
            listOf(
                LiveOcrLineBox("MITTENTE:", left = 20f, top = 140f, right = 180f, bottom = 165f),
                LiveOcrLineBox("Amazon EU S.r.l.", left = 20f, top = 168f, right = 240f, bottom = 192f),
                LiveOcrLineBox("Strada 5, 20089 Rozzano MI", left = 20f, top = 195f, right = 310f, bottom = 220f)
            ),
            // Recipient block should be framed with RECIPIENT_ADDR
            listOf(
                LiveOcrLineBox("DESTINATARIO:", left = 20f, top = 260f, right = 180f, bottom = 285f),
                LiveOcrLineBox("Giulia Bianchi", left = 20f, top = 290f, right = 220f, bottom = 315f),
                LiveOcrLineBox("Via Garibaldi 42, 10122 Torino TO", left = 20f, top = 320f, right = 390f, bottom = 348f)
            )
        )

        val highlights = aiService.classifyLiveHighlights(barcodes, ocrBlocks)
        assertEquals(2, highlights.size)
        assertEquals(LiveDetectionKind.BARCODE, highlights[0].kind)
        assertEquals("8800112233445", highlights[0].value)
        assertEquals("CODE39 • 8800112233445", highlights[0].label)

        assertEquals(LiveDetectionKind.RECIPIENT_ADDR, highlights[1].kind)
        assertTrue(highlights[1].value.contains("Via Garibaldi 42"))
        assertFalse(highlights.any { it.value.contains("Rozzano") })
    }

    @Test
    fun `live camera framing falls back to CODE39_TEXT when barcode box is absent`() {
        val ocrBlocks = listOf(
            listOf(
                LiveOcrLineBox("TRK-AB1234567", left = 30f, top = 50f, right = 280f, bottom = 90f)
            ),
            listOf(
                LiveOcrLineBox("Corso Francia 100", left = 30f, top = 150f, right = 260f, bottom = 180f),
                LiveOcrLineBox("10143 Torino TO", left = 30f, top = 185f, right = 240f, bottom = 215f)
            )
        )

        val highlights = aiService.classifyLiveHighlights(emptyList(), ocrBlocks)
        assertEquals(3, highlights.size)
        assertEquals(LiveDetectionKind.CODE39_TEXT, highlights[0].kind)
        assertEquals("TRK-AB1234567", highlights[0].value)
        assertEquals(LiveDetectionKind.RECIPIENT_ADDR, highlights[1].kind)
        assertEquals(LiveDetectionKind.RECIPIENT_ADDR, highlights[2].kind)
    }

    @Test
    fun `ocr lookalike repair fixes CAP digits street typos and city before CAP`() {
        val raw = """
            SPETT.LE:
            Marco Bellini - Tel: 347 8899001
            V1a Mazzini 15
            1O122 Torino TO
            *8800112233445*
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertEquals("Via Mazzini 15, 10122 Torino TO", res.address)
        assertEquals("Marco Bellini", res.recipientName)
        assertEquals("347 8899001", res.phoneNumber)
        assertEquals("8800112233445", res.code39)

        val cityFirst = aiService.parseTextOffline(
            """
            Elena Conti
            Corso Francia 200
            Torino (TO) 10145
            """.trimIndent()
        )
        assertEquals("Corso Francia 200, 10145 Torino (TO)", cityFirst.address)
    }

    @Test
    fun `blank line between CAP and street keeps full address paired and repairs UPU tracking`() {
        val raw = """
            RACCOMANDATA A.R.
            Codice: RR12O4567B9IT
            DESTINATARIO:
            Luca Ferri
            10121 Torino TO

            Via Po 24
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertEquals("RACCOMANDATA", res.parcelType)
        assertEquals("RR120456789IT", res.code39)
        assertEquals("Via Po 24, 10121 Torino TO", res.address)
        assertEquals("Luca Ferri", res.recipientName)
    }

    @Test
    fun `spatial block ordering merges split horizontal street and civic fragments and rejects false code`() {
        val blocks = listOf(
            listOf(
                LiveOcrLineBox("Giulia Rossi", left = 40f, top = 80f, right = 220f, bottom = 104f),
                LiveOcrLineBox("Via Roma", left = 40f, top = 112f, right = 140f, bottom = 136f),
                LiveOcrLineBox("42/B", left = 152f, top = 113f, right = 200f, bottom = 136f),
                LiveOcrLineBox("10121 Torino TO", left = 40f, top = 142f, right = 230f, bottom = 166f)
            )
        )

        val spatialText = WayStoneAiService.buildSpatialOcrTextFromBlocks(blocks)
        assertTrue(spatialText.contains("Via Roma 42/B"))

        val res = aiService.parseTextOffline(spatialText)
        assertEquals("Via Roma 42/B, 10121 Torino TO", res.address)
        assertEquals("Giulia Rossi", res.recipientName)
        assertEquals("", res.code39)
    }

    @Test
    fun `header-only corporate sender above unlabelled recipient does not swallow recipient address`() {
        val raw = """
            MITTENTE: Amazon EU S.r.l.
            *8800112233445*
            Giulia Bianchi
            Via Garibaldi 42
            10122 Torino TO
            Tel: 347 1234567
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertEquals("8800112233445", res.code39)
        assertEquals("Via Garibaldi 42, 10122 Torino TO", res.address)
        assertEquals("Giulia Bianchi", res.recipientName)
        assertEquals("347 1234567", res.phoneNumber)

        // Same case even without barcode divider or blank lines
        val noDivider = """
            MITTENTE:
            Amazon EU S.r.l.
            Mario Rossi
            Via Roma 10
            10121 Torino TO
        """.trimIndent()
        val res2 = aiService.parseTextOffline(noDivider)
        assertEquals("Via Roma 10, 10121 Torino TO", res2.address)
        assertEquals("Mario Rossi", res2.recipientName)
    }

    @Test
    fun `split cap and city lines and trailing city-before-cap phone clutter still parse full address`() {
        val splitCapFirst = """
            Elena Conti
            Via Po 15
            10124
            Torino TO
        """.trimIndent()
        assertEquals("Via Po 15, 10124 Torino TO", aiService.parseTextOffline(splitCapFirst).address)

        val splitCityFirst = """
            Marco Verdi
            Corso Francia 200
            Torino (TO)
            10145
        """.trimIndent()
        assertEquals("Corso Francia 200, 10145 Torino (TO)", aiService.parseTextOffline(splitCityFirst).address)

        val trailingPhoneAfterCityCap = """
            Luca Neri
            Via Lagrange 8
            Torino (TO) 10123 - Tel: 333 1234567
        """.trimIndent()
        val res3 = aiService.parseTextOffline(trailingPhoneAfterCityCap)
        assertEquals("Via Lagrange 8, 10123 Torino (TO)", res3.address)
        assertEquals("333 1234567", res3.phoneNumber)
    }

    @Test
    fun `sole commercial recipient with Srl and implicit street with scala interno keep address`() {
        val srlRecipient = """
            Studio Beta S.r.l.
            Via Roma 10
            10121 Torino TO
            011 9988776
        """.trimIndent()
        val res = aiService.parseTextOffline(srlRecipient)
        assertEquals("Via Roma 10, 10121 Torino TO", res.address)

        val implicitWithScala = """
            Francesca Neri
            Garibaldi 18 scala B int 4
            10122 Torino TO
        """.trimIndent()
        val res2 = aiService.parseTextOffline(implicitWithScala)
        assertEquals("Garibaldi 18 scala B int 4, 10122 Torino TO", res2.address)
        assertEquals("Francesca Neri", res2.recipientName)
    }
}
