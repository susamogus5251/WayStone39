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
    fun `spatial OCR reconstructs horizontal CAP and city fragments and preserves left-to-right column separation`() {
        val blocks = listOf(
            // Top-left sender block
            WayStoneAiService.SpatialOcrBlock(
                text = "MITTENTE:\nAmazon EU",
                left = 20, top = 40, right = 260, bottom = 120,
                lines = listOf(
                    WayStoneAiService.SpatialOcrLine("MITTENTE:", 20, 40, 140, 62),
                    WayStoneAiService.SpatialOcrLine("Amazon EU Srl", 20, 66, 220, 90),
                    WayStoneAiService.SpatialOcrLine("Strada 5, 20089 Rozzano MI", 20, 94, 260, 118)
                )
            ),
            // Recipient block with CAP and city printed side-by-side on the same Y band
            WayStoneAiService.SpatialOcrBlock(
                text = "DESTINATARIO:\nSara Fontana",
                left = 300, top = 160, right = 740, bottom = 280,
                lines = listOf(
                    WayStoneAiService.SpatialOcrLine("DESTINATARIO:", 300, 160, 460, 185),
                    WayStoneAiService.SpatialOcrLine("Sara Fontana", 300, 190, 500, 215),
                    WayStoneAiService.SpatialOcrLine("Via Mazzini 14", 300, 220, 520, 245),
                    WayStoneAiService.SpatialOcrLine("10123", 300, 250, 380, 275),
                    WayStoneAiService.SpatialOcrLine("Torino TO", 395, 250, 520, 275)
                )
            )
        )

        val reconstructed = aiService.reconstructSpatialTextFromBlocks(blocks)
        val res = aiService.parseTextOffline(reconstructed)
        assertEquals("Via Mazzini 14, 10123 Torino TO", res.address)
        assertEquals("Sara Fontana", res.recipientName)
    }

    @Test
    fun `OCR CAP typo recovery and split CAP plus city lines resolve full address`() {
        val raw = """
            DESTINATARIO:
            Matteo Villa
            Via Dante 22
            I0121
            Torino TO
            Tel: 340 1122334
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertEquals("Via Dante 22, 10121 Torino TO", res.address)
        assertEquals("Matteo Villa", res.recipientName)
    }

    @Test
    fun `address without CAP but with city and province recovers street and city cleanly`() {
        val raw = """
            DESTINATARIO:
            Chiara Gallo
            Corso Francia 100
            Torino (TO)
            335 7788990
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertTrue("Expected Corso Francia 100, Torino in '${res.address}'", res.address.contains("Corso Francia 100"))
        assertTrue("Expected Torino in '${res.address}'", res.address.contains("Torino"))
    }

    @Test
    fun `inline intercom note on street line moves to details and keeps street clean`() {
        val raw = """
            Lorenzo Ferri
            Via Po 15 - Citofono Ferri Scala A
            10124 Torino TO
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertEquals("Via Po 15, 10124 Torino TO", res.address)
        assertTrue("Expected Citofono note in '${res.details}'", res.details.contains("Citofono Ferri", ignoreCase = true))
    }

    @Test
    fun `fused civic number on street separates cleanly`() {
        val raw = """
            Paola Rizzo
            Via Roma12
            10121 Torino TO
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertEquals("Via Roma 12, 10121 Torino TO", res.address)
    }

    @Test
    fun `inline note before CAP does not swallow CAP and city`() {
        val raw = """
            DESTINATARIO:
            Luca Bianchi
            Via Roma 12, Scala B, Piano 2, 10121 Torino TO
            347 1234567
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertEquals("Via Roma 12, 10121 Torino TO", res.address)
        assertEquals("Luca Bianchi", res.recipientName)
        assertEquals("347 1234567", res.phoneNumber)
        assertTrue("Expected Scala B in details '${res.details}'", res.details.contains("Scala B"))
        assertTrue("Expected Piano 2 in details '${res.details}'", res.details.contains("Piano 2"))
    }

    @Test
    fun `magazzino and bar words do not trigger raccomandata while AG and AR do`() {
        val paccoRaw = """
            DESTINATARIO:
            Bar Centrale
            Presso Magazzino Sud
            Via Garibaldi 8
            10122 Torino TO
        """.trimIndent()
        val paccoRes = aiService.parseTextOffline(paccoRaw)
        assertEquals("PACCO", paccoRes.parcelType)

        val raccArRaw = """
            RACCOMANDATA A/R
            Mario Verdi
            Via Po 10
            10124 Torino TO
        """.trimIndent()
        assertEquals("RACCOMANDATA", aiService.parseTextOffline(raccArRaw).parcelType)

        val agRaw = """
            AG 45912 - Atti Giudiziari
            Elena Conti
            Corso Francia 20
            10143 Torino TO
        """.trimIndent()
        assertEquals("RACCOMANDATA", aiService.parseTextOffline(agRaw).parcelType)
    }

    @Test
    fun `tracking code extraction prefers labeled LDV over phone and avoids zero padding`() {
        val raw = """
            DESTINATARIO:
            Marco Gialli
            Tel: 3471234567
            LDV: AB12345678
            Via Milano 44
            10122 Torino TO
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertEquals("AB12345678", res.code39)
        assertEquals("3471234567", res.phoneNumber)
        assertEquals("Marco Gialli", res.recipientName)
        assertEquals("Via Milano 44, 10122 Torino TO", res.address)
    }

    @Test
    fun `recipient line with salutation phone and inline note splits all categories`() {
        val raw = """
            C.A. Mario Rossi - Tel 347/1234567 (Scala B)
            Via Cavour 19
            10123 Torino TO
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertEquals("Mario Rossi", res.recipientName)
        assertEquals("347/1234567", res.phoneNumber)
        assertEquals("Via Cavour 19, 10123 Torino TO", res.address)
        assertTrue("Expected Scala B in details '${res.details}'", res.details.contains("Scala B"))
    }

    @Test
    fun `cognome and nome labeled lines combine cleanly`() {
        val raw = """
            COGNOME: Bianchi
            NOME: Chiara
            Via Garibaldi 3
            10122 Torino TO
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertEquals("Chiara Bianchi", res.recipientName)
        assertEquals("Via Garibaldi 3, 10122 Torino TO", res.address)
    }

    @Test
    fun `single line CAP city followed by dash street and swapped city CAP both resolve`() {
        val res1 = aiService.parseTextOffline("DESTINATARIO: Giulio Ferri\n10121 Torino TO - Via Roma 12")
        assertEquals("Via Roma 12, 10121 Torino TO", res1.address)
        assertEquals("Giulio Ferri", res1.recipientName)

        val res2 = aiService.parseTextOffline("DESTINATARIO: Sara Gallo\nVia Mazzini 5\nTorino (TO) 10123")
        assertEquals("Via Mazzini 5, 10123 Torino (TO)", res2.address)
        assertEquals("Sara Gallo", res2.recipientName)
    }

    @Test
    fun `courier boilerplate is rejected as recipient or address`() {
        val raw = """
            BRT Corriere Espresso
            GLS Italy S.p.A.
            RICEVUTA DI CONSEGNA
            DESTINATARIO:
            Anna Neri
            Via Lagrange 11
            10123 Torino TO
        """.trimIndent()

        val res = aiService.parseTextOffline(raw)
        assertEquals("Anna Neri", res.recipientName)
        assertEquals("Via Lagrange 11, 10123 Torino TO", res.address)
    }

    @Test
    fun `spatial anchor tolerant banding avoids Y-boundary cliff splits`() {
        // top=39 and top=43 straddle a naive 40px integer division cliff
        val blocks = listOf(
            WayStoneAiService.SpatialOcrBlock(
                text = "10121\nTorino TO",
                left = 40, top = 39, right = 350, bottom = 72,
                lines = listOf(
                    WayStoneAiService.SpatialOcrLine("10121", 40, 39, 130, 68),
                    WayStoneAiService.SpatialOcrLine("Torino TO", 145, 43, 350, 72)
                )
            )
        )
        val reconstructed = aiService.reconstructSpatialTextFromBlocks(blocks)
        assertEquals("10121 Torino TO", reconstructed.trim())
    }

    @Test
    fun `postSanitizeScanResult untangles street placed in recipientName and trailing phone`() {
        val swapped = com.example.ai.LabelScanResult(
            code39 = "TRK-998877",
            ambiguousChars = emptyList(),
            parcelType = "PACCO",
            address = "",
            recipientName = "Via Mazzini 14, 10123 Torino TO - C.A. Paolo Conti - Tel 347 1122334",
            phoneNumber = "",
            details = "Peso 1.2 kg • Citofono Conti",
            usedOnlineAi = true
        )

        val clean = aiService.postSanitizeScanResult(swapped)
        assertEquals("Via Mazzini 14, 10123 Torino TO", clean.address)
        assertEquals("Paolo Conti", clean.recipientName)
        assertEquals("347 1122334", clean.phoneNumber)
        assertEquals("Citofono Conti", clean.details)
    }
}
