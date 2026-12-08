package com.example

import androidx.room.Room
import com.example.data.local.AddressNormalizer
import com.example.data.local.ArchiveMergeStrategy
import com.example.data.local.LearnedAddressArchiveCodec
import com.example.data.local.LearnedAddressEntity
import com.example.data.local.WayStoneDatabase
import com.example.data.local.WayStoneRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LearnedCoordinateArchiveTest {

    private lateinit var db: WayStoneDatabase
    private lateinit var repository: WayStoneRepository

    @Before
    fun setupDb() {
        db = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            WayStoneDatabase::class.java
        )
            .allowMainThreadQueries()
            .build()
        repository = WayStoneRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun normalizer_handlesItalianAddressesAndRejectsPlaceholders() {
        assertTrue(AddressNormalizer.isPlaceholderAddress("Indirizzo da verificare"))
        assertTrue(AddressNormalizer.isPlaceholderAddress("Senza indirizzo"))
        assertTrue(AddressNormalizer.isPlaceholderAddress("Posizione attuale (45.0703, 7.6869)"))
        assertTrue(AddressNormalizer.isPlaceholderAddress("ab"))

        assertFalse(AddressNormalizer.isValidCoordinatePair(0.0, 0.0))
        assertFalse(AddressNormalizer.isValidCoordinatePair(95.0, 7.6))
        assertFalse(AddressNormalizer.isValidCoordinatePair(Double.NaN, 7.6))
        assertTrue(AddressNormalizer.isValidCoordinatePair(45.0703, 7.6869))

        val k1 = AddressNormalizer.normalizeKey("Via Roma n° 12, 10121 Torino")
        val k2 = AddressNormalizer.normalizeKey("via roma 12 10121 torino")
        assertTrue(k1.isNotBlank())
        assertEquals(k1, k2)
        assertEquals(
            AddressNormalizer.stripCapFromKey(k1),
            AddressNormalizer.stripCapFromKey(AddressNormalizer.normalizeKey("Via Roma 12, Torino"))
        )
    }

    @Test
    fun codec_exportAndParseRoundtripPreservesEntriesAndSkipsInvalid() {
        val entries = listOf(
            LearnedAddressEntity(
                normalizedKey = "via garibaldi 10 10122 torino",
                displayAddress = "Via Garibaldi 10, 10122 Torino",
                latitude = 45.0731,
                longitude = 7.6815,
                recipientHint = "Mario Rossi",
                source = "MANUAL",
                correctionCount = 2,
                usageCount = 5,
                createdAt = 1_000_000L,
                updatedAt = 2_000_000L
            )
        )
        val json = LearnedAddressArchiveCodec.exportToJson(entries, exportedAt = 3_000_000L)
        val parsed = LearnedAddressArchiveCodec.parseFromJson(json)
        assertEquals(0, parsed.skippedInvalidCount)
        assertEquals(1, parsed.entries.size)
        val first = parsed.entries.first()
        assertEquals(45.0731, first.latitude, 1e-6)
        assertEquals(7.6815, first.longitude, 1e-6)
        assertEquals("Mario Rossi", first.recipientHint)
        assertEquals(2, first.correctionCount)
        assertEquals(5, first.usageCount)

        // Plain array + invalid entry mixed in
        val mixedArrayJson = """
            [
              {"address": "Corso Vittorio Emanuele II 44, Torino", "lat": 45.064, "lng": 7.678},
              {"address": "Indirizzo da verificare", "lat": 45.0, "lng": 7.0},
              {"address": "Via Po 1, Torino", "lat": 0.0, "lng": 0.0}
            ]
        """.trimIndent()
        val parsedMixed = LearnedAddressArchiveCodec.parseFromJson(mixedArrayJson)
        assertEquals(1, parsedMixed.entries.size)
        assertEquals(2, parsedMixed.skippedInvalidCount)
    }

    @Test
    fun mergeEntries_integratesMultipleArchivesAcrossStrategies() {
        val keyA = AddressNormalizer.normalizeKey("Via Roma 1, 10121 Torino")
        val keyB = AddressNormalizer.normalizeKey("Via Po 20, 10123 Torino")
        val keyC = AddressNormalizer.normalizeKey("Corso Francia 90, 10143 Torino")

        val local = listOf(
            LearnedAddressEntity(
                normalizedKey = keyA,
                displayAddress = "Via Roma 1, 10121 Torino",
                latitude = 45.0700,
                longitude = 7.6800,
                source = "MANUAL",
                correctionCount = 1,
                usageCount = 3,
                createdAt = 1000L,
                updatedAt = 5000L
            ),
            LearnedAddressEntity(
                normalizedKey = keyB,
                displayAddress = "Via Po 20, 10123 Torino",
                latitude = 45.0650,
                longitude = 7.6900,
                source = "MANUAL",
                correctionCount = 1,
                usageCount = 2,
                createdAt = 1000L,
                updatedAt = 2000L
            )
        )

        val imported = listOf(
            // keyA within ~5 meters -> should consolidate stats regardless of strategy
            LearnedAddressEntity(
                normalizedKey = keyA,
                displayAddress = "Via Roma 1, 10121 Torino (TO)",
                latitude = 45.07002,
                longitude = 7.68002,
                recipientHint = "Ufficio A",
                source = "MANUAL",
                correctionCount = 2,
                usageCount = 4,
                createdAt = 1500L,
                updatedAt = 6000L
            ),
            // keyB >100 meters away & newer timestamp
            LearnedAddressEntity(
                normalizedKey = keyB,
                displayAddress = "Via Po 20, 10123 Torino",
                latitude = 45.0680,
                longitude = 7.6950,
                source = "MANUAL",
                correctionCount = 1,
                usageCount = 1,
                createdAt = 1000L,
                updatedAt = 9000L
            ),
            // keyC brand new
            LearnedAddressEntity(
                normalizedKey = keyC,
                displayAddress = "Corso Francia 90, 10143 Torino",
                latitude = 45.0755,
                longitude = 7.6520,
                source = "MANUAL",
                correctionCount = 1,
                usageCount = 1,
                createdAt = 3000L,
                updatedAt = 3000L
            )
        )

        val newerResult = LearnedAddressArchiveCodec.mergeEntries(local, imported, ArchiveMergeStrategy.PREFER_NEWER)
        assertEquals(1, newerResult.addedCount)
        assertEquals(1, newerResult.updatedCount)
        assertEquals(1, newerResult.combinedCount)
        val mergedBNewer = newerResult.mergedEntries.first { it.normalizedKey == keyB }
        assertEquals(45.0680, mergedBNewer.latitude, 1e-6)
        val mergedANewer = newerResult.mergedEntries.first { it.normalizedKey == keyA }
        assertEquals(7, mergedANewer.usageCount)
        assertEquals(3, mergedANewer.correctionCount)
        assertEquals("Ufficio A", mergedANewer.recipientHint)

        val keepLocalResult = LearnedAddressArchiveCodec.mergeEntries(local, imported, ArchiveMergeStrategy.KEEP_LOCAL)
        val mergedBKeep = keepLocalResult.mergedEntries.first { it.normalizedKey == keyB }
        assertEquals(45.0650, mergedBKeep.latitude, 1e-6)
        assertEquals(3, mergedBKeep.usageCount)

        val preferImportedResult = LearnedAddressArchiveCodec.mergeEntries(local, imported, ArchiveMergeStrategy.PREFER_IMPORTED)
        val mergedBImported = preferImportedResult.mergedEntries.first { it.normalizedKey == keyB }
        assertEquals(45.0680, mergedBImported.latitude, 1e-6)
    }

    @Test
    fun repository_autoSaveAndLookupWorksOfflineAcrossCapVariationsAndIntegratesArchives() = runBlocking {
        val saved = repository.saveLearnedCoordinate(
            address = "Via Mazzini 15, 10123 Torino",
            latitude = 45.0621,
            longitude = 7.6852,
            recipientHint = "Studio Bianchi"
        )
        assertNotNull(saved)

        // Lookup without CAP should still resolve uniquely
        val matchedWithoutCap = requireNotNull(
            repository.findLearnedCoordinate("Via Mazzini 15, Torino", incrementUsage = true)
        )
        assertEquals(45.0621, matchedWithoutCap.latitude, 1e-6)
        assertEquals(7.6852, matchedWithoutCap.longitude, 1e-6)

        val afterUse = repository.findLearnedCoordinate("Via Mazzini 15, 10123 Torino", incrementUsage = false)
        assertEquals(1, afterUse?.usageCount)

        // Placeholder must never be saved
        assertNull(repository.saveLearnedCoordinate("Indirizzo da verificare", 45.0, 7.0))

        // Integrate another archive JSON
        val externalJson = LearnedAddressArchiveCodec.exportToJson(
            listOf(
                LearnedAddressEntity(
                    normalizedKey = AddressNormalizer.normalizeKey("Via Nizza 200, Torino"),
                    displayAddress = "Via Nizza 200, Torino",
                    latitude = 45.0322,
                    longitude = 7.6691,
                    source = "MANUAL",
                    correctionCount = 1,
                    usageCount = 2,
                    createdAt = 5000L,
                    updatedAt = 5000L
                )
            )
        )
        val parsed = LearnedAddressArchiveCodec.parseFromJson(externalJson)
        val mergeRes = repository.importAndMergeLearnedAddresses(
            incoming = parsed.entries,
            strategy = ArchiveMergeStrategy.PREFER_NEWER,
            skippedInvalidCount = parsed.skippedInvalidCount
        )
        assertEquals(1, mergeRes.addedCount)
        assertEquals(2, repository.getAllLearnedAddressesOnce().size)
    }

    @Test
    fun repository_manualStopCreatesLinkedParcelWithTypeThatCanBeSwitched() = runBlocking {
        val route = repository.ensureInitialRoute()
        val stopId = repository.addOrMergeStopWithParcel(
            routeId = route.id,
            address = "Via Po 14, 10123 Torino",
            recipientName = "Elena Conti",
            phoneNumber = "3401122334",
            code39 = "",
            parcelType = "RACCOMANDATA",
            inTrunk = false,
            details = "Citofono Conti",
            ambiguousPositions = "",
            latitude = 45.068,
            longitude = 7.689,
            createParcelWhenNoCode = true
        )
        val initialParcels = db.scannedParcelDao().getParcelsForStopOnce(stopId)
        assertEquals(1, initialParcels.size)
        assertEquals("RACCOMANDATA", initialParcels.first().parcelType)
        assertFalse(initialParcels.first().inTrunk)

        // Switch from RACCOMANDATA to PACCO after adding
        repository.updateParcel(initialParcels.first().copy(parcelType = "PACCO", inTrunk = true))
        val updatedParcels = db.scannedParcelDao().getParcelsForStopOnce(stopId)
        assertEquals("PACCO", updatedParcels.first().parcelType)
        assertTrue(updatedParcels.first().inTrunk)
    }
}
