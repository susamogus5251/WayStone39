package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import com.example.ai.AddressLookupCandidate
import com.example.ai.AppNetwork
import com.example.ai.RoadRoutingEngine
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.example.data.local.AddressNormalizer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.local.DeliveryStopEntity
import com.example.data.local.IcyRoadEntity
import com.example.ui.StopWithParcels
import com.example.util.LocalWayStoneSound
import com.example.util.UserCoordinates
import com.example.util.WayStoneSfx
import com.example.util.playSfx
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.util.Collections
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan

private object OsmTileLoader {
    private const val MAX_DISK_CACHE_BYTES = 18L * 1024L * 1024L
    private val memCache = LruCache<String, ImageBitmap>(72)
    private val failedTiles = Collections.synchronizedSet(mutableSetOf<String>())
    private val netSemaphore = Semaphore(4)
    private val rgb565Options = BitmapFactory.Options().apply {
        inPreferredConfig = Bitmap.Config.RGB_565
    }
    private val writesSincePrune = AtomicInteger(0)
    private val diskPruneLock = Any()

    fun getMemCached(z: Int, x: Int, y: Int): ImageBitmap? {
        val n = 1 shl z
        val wrappedX = ((x % n) + n) % n
        if (y < 0 || y >= n) return null
        return memCache.get("$z/$wrappedX/$y")
    }

    suspend fun getTileFromDisk(context: Context, z: Int, x: Int, y: Int): ImageBitmap? {
        val n = 1 shl z
        val wrappedX = ((x % n) + n) % n
        if (y < 0 || y >= n) return null
        val key = "$z/$wrappedX/$y"
        memCache.get(key)?.let { return it }

        return withContext(Dispatchers.IO) {
            try {
                val diskFile = File(context.cacheDir, "osm_tiles/$z/$wrappedX/$y.png")
                if (diskFile.exists()) {
                    val bmp = BitmapFactory.decodeFile(diskFile.absolutePath, rgb565Options)?.asImageBitmap()
                    if (bmp != null) {
                        memCache.put(key, bmp)
                        return@withContext bmp
                    }
                }
            } catch (_: Throwable) {
            }
            null
        }
    }

    suspend fun fetchTileFromNetwork(
        context: Context,
        z: Int,
        x: Int,
        y: Int
    ): ImageBitmap? {
        val n = 1 shl z
        val wrappedX = ((x % n) + n) % n
        if (y < 0 || y >= n) return null
        val key = "$z/$wrappedX/$y"
        memCache.get(key)?.let { return it }
        if (key in failedTiles) return null

        return netSemaphore.withPermit {
            withContext(Dispatchers.IO) {
                memCache.get(key)?.let { return@withContext it }
                val diskDir = File(context.cacheDir, "osm_tiles/$z/$wrappedX")
                val diskFile = File(diskDir, "$y.png")
                try {
                    val req = Request.Builder()
                        .url("https://tile.openstreetmap.org/$z/$wrappedX/$y.png")
                        .header("User-Agent", "WayStone39/1.0 (waystone39mailbox@gmail.com)")
                        .build()
                    AppNetwork.tileClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            if (resp.code in 400..499) failedTiles.add(key)
                            return@withContext null
                        }
                        val bytes = resp.body?.bytes() ?: return@withContext null
                        if (bytes.isEmpty()) return@withContext null
                        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, rgb565Options)
                            ?: return@withContext null
                        val imgBmp = bmp.asImageBitmap()
                        runCatching {
                            diskDir.mkdirs()
                            val tmpFile = File(diskDir, "$y.png.tmp.${System.nanoTime()}")
                            tmpFile.writeBytes(bytes)
                            if (!tmpFile.renameTo(diskFile)) {
                                diskFile.writeBytes(bytes)
                                tmpFile.delete()
                            }
                        }
                        memCache.put(key, imgBmp)
                        if (writesSincePrune.incrementAndGet() >= 24) {
                            writesSincePrune.set(0)
                            synchronized(diskPruneLock) {
                                pruneDiskCache(File(context.cacheDir, "osm_tiles"))
                            }
                        }
                        imgBmp
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                }
            }
        }
    }

    private fun pruneDiskCache(root: File) {
        if (!root.exists()) return
        val files = root.walkTopDown().filter { it.isFile && it.extension == "png" }.toList()
        var totalSize = files.sumOf { it.length() }
        if (totalSize <= MAX_DISK_CACHE_BYTES) return
        val sortedOldest = files.sortedBy { it.lastModified() }
        for (file in sortedOldest) {
            if (totalSize <= MAX_DISK_CACHE_BYTES * 3 / 4) break
            val len = file.length()
            if (file.delete()) {
                totalSize -= len
            }
        }
    }
}

private const val MIN_ZOOM_LEVEL = 5.0
private const val MAX_ZOOM_LEVEL = 18.5

private fun lonToWorldX(lon: Double, zoom: Double, tilePx: Double): Double =
    ((lon + 180.0) / 360.0) * 2.0.pow(zoom) * tilePx

private fun latToWorldY(lat: Double, zoom: Double, tilePx: Double): Double {
    val rad = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
    return (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * 2.0.pow(zoom) * tilePx
}

private fun worldXToLon(worldX: Double, zoom: Double, tilePx: Double): Double =
    (worldX / (2.0.pow(zoom) * tilePx)) * 360.0 - 180.0

private fun worldYToLat(worldY: Double, zoom: Double, tilePx: Double): Double {
    val n = PI - 2.0 * PI * (worldY / (2.0.pow(zoom) * tilePx))
    return Math.toDegrees(atan(sinh(n)))
}

private fun fitBoundsZoom(
    points: List<Pair<Double, Double>>,
    viewWidthPx: Int,
    viewHeightPx: Int,
    tilePx: Double
): Triple<Double, Double, Double>? {
    val validPoints = points.filter { AddressNormalizer.isValidCoordinatePair(it.first, it.second) }
    if (validPoints.isEmpty()) return null
    val minLat = validPoints.minOf { it.first }
    val maxLat = validPoints.maxOf { it.first }
    val minLng = validPoints.minOf { it.second }
    val maxLng = validPoints.maxOf { it.second }
    val centerLat = ((minLat + maxLat) / 2.0).coerceIn(-85.0, 85.0)
    val centerLng = ((minLng + maxLng) / 2.0).coerceIn(-180.0, 180.0)
    if (validPoints.size == 1 || (abs(maxLat - minLat) < 1e-4 && abs(maxLng - minLng) < 1e-4)) {
        return Triple(centerLat, centerLng, 15.0)
    }

    val targetW = (viewWidthPx * 0.78).coerceAtLeast(80.0)
    val targetH = (viewHeightPx * 0.72).coerceAtLeast(80.0)
    val baseSpanX = (lonToWorldX(maxLng, 0.0, tilePx) - lonToWorldX(minLng, 0.0, tilePx)).coerceAtLeast(1e-7)
    val baseSpanY = (latToWorldY(minLat, 0.0, tilePx) - latToWorldY(maxLat, 0.0, tilePx)).coerceAtLeast(1e-7)
    val zoomX = ln(targetW / baseSpanX) / ln(2.0)
    val zoomY = ln(targetH / baseSpanY) / ln(2.0)
    val rawFit = minOf(zoomX, zoomY)
    val fitZoom = (if (rawFit.isFinite()) rawFit else 12.0).coerceIn(7.5, 16.0)
    return Triple(centerLat, centerLng, fitZoom)
}

@Composable
fun InAppMapPreview(
    stops: List<StopWithParcels>,
    icyRoads: List<IcyRoadEntity>,
    startLat: Double?,
    startLng: Double?,
    endLat: Double?,
    endLng: Double?,
    userLocation: UserCoordinates?,
    isOnline: Boolean,
    isDarkTheme: Boolean,
    onCenterOnUserRequest: () -> Unit,
    modifier: Modifier = Modifier,
    routePolyline: List<Pair<Double, Double>> = emptyList(),
    routeVersion: Long = 0L,
    activeStopId: Long? = null,
    cornerRadius: Dp = 18.dp,
    pickerMode: Boolean = false,
    pickedLat: Double? = null,
    pickedLng: Double? = null,
    pickerFocusTrigger: Int = 0,
    onMapTapCoordinates: ((Double, Double) -> Unit)? = null,
    zoneDrawMode: Boolean = false,
    isBrushToolActive: Boolean = false,
    brushRadiusMeters: Double = 100.0,
    draftBrushStrokes: List<List<Pair<Double, Double>>> = emptyList(),
    onDraftStrokeComplete: ((List<Pair<Double, Double>>) -> Unit)? = null
) {
    val context = LocalContext.current
    val sfx = LocalWayStoneSound.current
    val density = LocalDensity.current.density

    val initialLat = pickedLat
        ?: stops.firstOrNull { it.stop.latitude != null }?.stop?.latitude
        ?: userLocation?.latitude
        ?: startLat
        ?: 45.0703 // Torino / Piemonte default
    val initialLng = pickedLng
        ?: stops.firstOrNull { it.stop.longitude != null }?.stop?.longitude
        ?: userLocation?.longitude
        ?: startLng
        ?: 7.6869

    var centerLat by remember { mutableDoubleStateOf(initialLat) }
    var centerLng by remember { mutableDoubleStateOf(initialLng) }
    var zoomLevel by remember { mutableDoubleStateOf(if (zoneDrawMode) 14.5 else 13.0) }
    var userHasPanned by remember { mutableStateOf(false) }

    var activeBrushStroke by remember { mutableStateOf<List<Pair<Double, Double>>>(emptyList()) }
    var activeBrushFingerPos by remember { mutableStateOf<Offset?>(null) }

    LaunchedEffect(pickerFocusTrigger) {
        if (pickerMode && pickerFocusTrigger > 0 && pickedLat != null && pickedLng != null) {
            centerLat = pickedLat
            centerLng = pickedLng
            if (zoomLevel < 15.5) zoomLevel = 16.0
        }
    }

    val firstGeoStop = stops.firstOrNull { it.stop.latitude != null && it.stop.longitude != null }

    LaunchedEffect(
        firstGeoStop?.stop?.id,
        firstGeoStop?.stop?.latitude,
        firstGeoStop?.stop?.longitude
    ) {
        val lat = firstGeoStop?.stop?.latitude
        val lng = firstGeoStop?.stop?.longitude
        if (!pickerMode && !zoneDrawMode && !userHasPanned && routeVersion == 0L && lat != null && lng != null) {
            centerLat = lat
            centerLng = lng
        }
    }

    LaunchedEffect(userLocation) {
        if (!userHasPanned && userLocation != null && pickedLat == null && firstGeoStop == null && routeVersion == 0L) {
            centerLat = userLocation.latitude
            centerLng = userLocation.longitude
        }
    }

    val tileCache = remember { mutableStateMapOf<String, ImageBitmap>() }
    val routePath = remember { Path() }
    val brushPath = remember { Path() }
    val icyDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(18f, 12f), 0f) }
    val brushRingEffect = remember { PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f) }
    val routeOuterStroke = remember { Stroke(width = 16f, cap = StrokeCap.Round, join = StrokeJoin.Round) }
    val routeInnerStroke = remember { Stroke(width = 7f, cap = StrokeCap.Round, join = StrokeJoin.Round) }
    val tileSizePx = remember(density) {
        (256f * (density * 0.65f).coerceIn(1.0f, 2.0f)).toInt().coerceAtLeast(256)
    }
    val tilePxDouble = tileSizePx.toDouble()

    val primaryGreen = MaterialTheme.colorScheme.primary
    val bgColor = if (isDarkTheme) Color(0xFF1A2022) else Color(0xFFEFF5F2)
    val gridColor = if (isDarkTheme) Color(0xFF2B3538) else Color(0xFFCDE0D7)
    val labelBgColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
    val clipShape = RoundedCornerShape(cornerRadius)

    val currentPickerCallback by rememberUpdatedState(onMapTapCoordinates)
    val currentBrushToolActive by rememberUpdatedState(zoneDrawMode && isBrushToolActive)
    val currentOnDraftStrokeComplete by rememberUpdatedState(onDraftStrokeComplete)

    BoxWithConstraints(
        modifier = modifier
            .clip(clipShape)
            .background(bgColor)
            .then(
                if (cornerRadius > 0.dp) {
                    Modifier.border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), clipShape)
                } else {
                    Modifier
                }
            )
    ) {
        val viewWidthPx = constraints.maxWidth.coerceAtLeast(1)
        val viewHeightPx = constraints.maxHeight.coerceAtLeast(1)

        // Auto-fit entire route bounding box whenever a route optimization completes
        LaunchedEffect(routeVersion, viewWidthPx, viewHeightPx) {
            if (!pickerMode && routeVersion > 0L) {
                val pointsToFit = buildList {
                    if (startLat != null && startLng != null) add(startLat to startLng)
                    stops.forEach { item ->
                        val lat = item.stop.latitude
                        val lng = item.stop.longitude
                        if (item.stop.isAddressFound && lat != null && lng != null) {
                            add(lat to lng)
                        }
                    }
                    if (endLat != null && endLng != null) add(endLat to endLng)
                    routePolyline.forEach { add(it) }
                }
                fitBoundsZoom(pointsToFit, viewWidthPx, viewHeightPx, tilePxDouble)?.let { (fLat, fLng, fZoom) ->
                    centerLat = fLat
                    centerLng = fLng
                    zoomLevel = fZoom
                    userHasPanned = false
                }
            }
        }

        val tileZoom = floor(zoomLevel).toInt().coerceIn(5, 18)
        val tileCountPerAxis = 1 shl tileZoom
        val tileScaleFactor = 2.0.pow(zoomLevel - tileZoom)
        val renderedTilePx = tilePxDouble * tileScaleFactor
        val safeCenterLat = centerLat.takeIf { it.isFinite() }?.coerceIn(-85.0, 85.0) ?: 45.0703
        val safeCenterLng = centerLng.takeIf { it.isFinite() }?.coerceIn(-180.0, 180.0) ?: 7.6869
        val centerWXBounds = lonToWorldX(safeCenterLng, zoomLevel, tilePxDouble)
        val centerWYBounds = latToWorldY(safeCenterLat, zoomLevel, tilePxDouble)
        val rawMinTileX = floor((centerWXBounds - viewWidthPx / 2.0) / renderedTilePx).toInt()
        val rawMaxTileX = floor((centerWXBounds + viewWidthPx / 2.0) / renderedTilePx).toInt()
        val rawMinTileY = floor((centerWYBounds - viewHeightPx / 2.0) / renderedTilePx).toInt()
        val rawMaxTileY = floor((centerWYBounds + viewHeightPx / 2.0) / renderedTilePx).toInt()
        val minTileX = rawMinTileX
        val maxTileX = minOf(rawMaxTileX, rawMinTileX + 14)
        val minTileY = rawMinTileY.coerceIn(0, tileCountPerAxis - 1)
        val maxTileY = minOf(rawMaxTileY, rawMinTileY + 14).coerceIn(minTileY, tileCountPerAxis - 1)

        // 1. Immediate disk & memory hydration for all visible viewport tiles + memory pruning
        LaunchedEffect(tileZoom, minTileX, maxTileX, minTileY, maxTileY) {
            if (tileCache.size > 64) {
                val visiblePrefix = "$tileZoom/"
                val staleKeys = tileCache.keys.filter { !it.startsWith(visiblePrefix) }.take(tileCache.size - 48)
                staleKeys.forEach { tileCache.remove(it) }
                if (tileCache.size > 64) {
                    tileCache.keys.take(tileCache.size - 48).forEach { tileCache.remove(it) }
                }
            }
            val missing = mutableListOf<Pair<Int, Int>>()
            for (tx in minTileX..maxTileX) {
                for (ty in minTileY..maxTileY) {
                    val key = "$tileZoom/$tx/$ty"
                    if (!tileCache.containsKey(key)) {
                        val mem = OsmTileLoader.getMemCached(tileZoom, tx, ty)
                        if (mem != null) {
                            tileCache[key] = mem
                        } else {
                            missing.add(tx to ty)
                        }
                    }
                }
            }
            if (missing.isNotEmpty()) {
                coroutineScope {
                    missing.map { (tx, ty) ->
                        async {
                            val diskTile = OsmTileLoader.getTileFromDisk(context, tileZoom, tx, ty)
                            if (diskTile != null) {
                                tileCache["$tileZoom/$tx/$ty"] = diskTile
                            }
                        }
                    }.awaitAll()
                }
            }
        }

        // 2. Debounced network fetch covering the viewport (saves cellular data & battery on pinch-zoom)
        LaunchedEffect(tileZoom, minTileX, maxTileX, minTileY, maxTileY, isOnline) {
            if (!isOnline) return@LaunchedEffect
            delay(220L)
            val toFetch = mutableListOf<Pair<Int, Int>>()
            for (tx in minTileX..maxTileX) {
                for (ty in minTileY..maxTileY) {
                    val key = "$tileZoom/$tx/$ty"
                    if (!tileCache.containsKey(key) && OsmTileLoader.getMemCached(tileZoom, tx, ty) == null) {
                        toFetch.add(tx to ty)
                    }
                }
            }
            if (toFetch.isNotEmpty()) {
                coroutineScope {
                    toFetch.map { (tx, ty) ->
                        async {
                            val netTile = OsmTileLoader.fetchTileFromNetwork(context, tileZoom, tx, ty)
                            if (netTile != null) {
                                tileCache["$tileZoom/$tx/$ty"] = netTile
                            }
                        }
                    }.awaitAll()
                }
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                // Pinch-to-zoom + pan + single-finger brush painting when zoneDrawMode && isBrushToolActive
                .pointerInput(tilePxDouble) {
                    awaitEachGesture {
                        val firstDown = awaitFirstDown(requireUnconsumed = false)

                        fun screenOffsetToLatLng(pos: Offset): Pair<Double, Double> {
                            val curWX = lonToWorldX(centerLng, zoomLevel, tilePxDouble)
                            val curWY = latToWorldY(centerLat, zoomLevel, tilePxDouble)
                            val targetWX = curWX + (pos.x - size.width / 2f)
                            val targetWY = curWY + (pos.y - size.height / 2f)
                            val lat = worldYToLat(targetWY, zoomLevel, tilePxDouble).coerceIn(-85.0, 85.0)
                            val lng = worldXToLon(targetWX, zoomLevel, tilePxDouble).coerceIn(-180.0, 180.0)
                            return lat to lng
                        }

                        var zoomAccumulator = 1f
                        var panAccumulator = Offset.Zero
                        var pastTouchSlop = false
                        var drawingActive = currentBrushToolActive
                        var lastRecordedScreenPos: Offset? = if (drawingActive) firstDown.position else null
                        val localStrokePoints = mutableListOf<Pair<Double, Double>>()
                        if (drawingActive) {
                            firstDown.consume()
                            localStrokePoints.add(screenOffsetToLatLng(firstDown.position))
                            activeBrushStroke = localStrokePoints.toList()
                            activeBrushFingerPos = firstDown.position
                        }
                        val touchSlop = viewConfiguration.touchSlop

                        do {
                            val event = awaitPointerEvent()
                            val activePointers = event.changes.count { it.pressed }
                            val canceled = event.changes.any { it.isConsumed }
                            if (canceled) break

                            // Two or more fingers always switch to pinch-to-zoom & pan cleanly
                            if (activePointers >= 2 && drawingActive) {
                                if (localStrokePoints.size >= 3) {
                                    currentOnDraftStrokeComplete?.invoke(localStrokePoints.toList())
                                }
                                localStrokePoints.clear()
                                activeBrushStroke = emptyList()
                                activeBrushFingerPos = null
                                drawingActive = false
                                pastTouchSlop = true
                            }

                            if (drawingActive) {
                                val primary = event.changes.firstOrNull { it.pressed }
                                if (primary != null) {
                                    val pos = primary.position
                                    activeBrushFingerPos = pos
                                    val prev = lastRecordedScreenPos
                                    if (prev == null || hypot((pos.x - prev.x).toDouble(), (pos.y - prev.y).toDouble()) >= 6.0) {
                                        localStrokePoints.add(screenOffsetToLatLng(pos))
                                        activeBrushStroke = localStrokePoints.toList()
                                        lastRecordedScreenPos = pos
                                    }
                                    primary.consume()
                                }
                            } else {
                                val zoomChange = event.calculateZoom()
                                val panChange = event.calculatePan()

                                if (!pastTouchSlop) {
                                    zoomAccumulator *= zoomChange
                                    panAccumulator += panChange
                                    val centroidSize = event.calculateCentroidSize(useCurrent = false)
                                    val zoomMotion = abs(1f - zoomAccumulator) * centroidSize
                                    val panMotion = panAccumulator.getDistance()
                                    if (activePointers >= 2 || zoomMotion > touchSlop || panMotion > touchSlop) {
                                        pastTouchSlop = true
                                    }
                                }

                                if (pastTouchSlop) {
                                    val centroid = event.calculateCentroid(useCurrent = false)
                                    val hasTransform = zoomChange != 1f || panChange != Offset.Zero
                                    if (hasTransform) {
                                        userHasPanned = true
                                        val oldZoom = zoomLevel
                                        if (zoomChange != 1f && centroid != Offset.Unspecified) {
                                            val newZoom = (oldZoom + ln(zoomChange.toDouble()) / ln(2.0))
                                                .coerceIn(MIN_ZOOM_LEVEL, MAX_ZOOM_LEVEL)
                                            val curWX = lonToWorldX(centerLng, oldZoom, tilePxDouble)
                                            val curWY = latToWorldY(centerLat, oldZoom, tilePxDouble)
                                            val focusWX = curWX + (centroid.x - size.width / 2f)
                                            val focusWY = curWY + (centroid.y - size.height / 2f)
                                            val focusLng = worldXToLon(focusWX, oldZoom, tilePxDouble)
                                            val focusLat = worldYToLat(focusWY, oldZoom, tilePxDouble)

                                            val newFocusWX = lonToWorldX(focusLng, newZoom, tilePxDouble)
                                            val newFocusWY = latToWorldY(focusLat, newZoom, tilePxDouble)
                                            val newCenterWX = newFocusWX - (centroid.x - size.width / 2f) - panChange.x
                                            val newCenterWY = newFocusWY - (centroid.y - size.height / 2f) - panChange.y

                                            zoomLevel = newZoom
                                            centerLng = worldXToLon(newCenterWX, newZoom, tilePxDouble)
                                            centerLat = worldYToLat(newCenterWY, newZoom, tilePxDouble).coerceIn(-85.0, 85.0)
                                        } else {
                                            val curWX = lonToWorldX(centerLng, oldZoom, tilePxDouble) - panChange.x
                                            val curWY = latToWorldY(centerLat, oldZoom, tilePxDouble) - panChange.y
                                            centerLng = worldXToLon(curWX, oldZoom, tilePxDouble)
                                            centerLat = worldYToLat(curWY, oldZoom, tilePxDouble).coerceIn(-85.0, 85.0)
                                        }
                                        event.changes.forEach {
                                            if (it.positionChanged()) it.consume()
                                        }
                                    } else if (activePointers >= 2) {
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            }
                        } while (event.changes.any { it.pressed })

                        if (drawingActive && localStrokePoints.isNotEmpty()) {
                            currentOnDraftStrokeComplete?.invoke(localStrokePoints.toList())
                        }
                        activeBrushStroke = emptyList()
                        activeBrushFingerPos = null
                    }
                }
                .pointerInput(pickerMode, tilePxDouble) {
                    if (pickerMode && currentPickerCallback != null) {
                        detectTapGestures { offset ->
                            val centerWX = lonToWorldX(centerLng, zoomLevel, tilePxDouble)
                            val centerWY = latToWorldY(centerLat, zoomLevel, tilePxDouble)
                            val targetWX = centerWX + (offset.x - size.width / 2f)
                            val targetWY = centerWY + (offset.y - size.height / 2f)
                            currentPickerCallback?.invoke(
                                worldYToLat(targetWY, zoomLevel, tilePxDouble),
                                worldXToLon(targetWX, zoomLevel, tilePxDouble)
                            )
                        }
                    }
                }
        ) {
            val renderLat = centerLat.takeIf { it.isFinite() }?.coerceIn(-85.0, 85.0) ?: 45.0703
            val renderLng = centerLng.takeIf { it.isFinite() }?.coerceIn(-180.0, 180.0) ?: 7.6869
            val centerWX = lonToWorldX(renderLng, zoomLevel, tilePxDouble)
            val centerWY = latToWorldY(renderLat, zoomLevel, tilePxDouble)
            val halfW = size.width / 2f
            val halfH = size.height / 2f

            fun toScreen(lat: Double, lng: Double): Offset {
                val wx = lonToWorldX(lng, zoomLevel, tilePxDouble)
                val wy = latToWorldY(lat, zoomLevel, tilePxDouble)
                return Offset(
                    x = (wx - centerWX + halfW).toFloat(),
                    y = (wy - centerWY + halfH).toFloat()
                )
            }

            val metersPerPx = (40_075_016.686 * cos(Math.toRadians(renderLat)).coerceAtLeast(0.1)) /
                (2.0.pow(zoomLevel) * tilePxDouble)

            fun drawBrushZoneStrokes(
                strokes: List<List<Pair<Double, Double>>>,
                radiusMeters: Double,
                washColor: Color,
                coreColor: Color,
                spineColor: Color
            ) {
                val radiusPx = (radiusMeters / metersPerPx).toFloat().coerceIn(10f, 640f)
                val outerStroke = Stroke(
                    width = radiusPx * 2f,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
                val innerStroke = Stroke(
                    width = (radiusPx * 0.48f).coerceIn(6f, 24f),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
                val spineStroke = Stroke(
                    width = 5f,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                    pathEffect = icyDashEffect
                )

                strokes.forEach { stroke ->
                    if (stroke.isEmpty()) return@forEach
                    if (stroke.size == 1) {
                        val pt = toScreen(stroke.first().first, stroke.first().second)
                        drawCircle(washColor, radius = radiusPx, center = pt)
                        drawCircle(coreColor, radius = radiusPx, center = pt, style = Stroke(width = 3f, pathEffect = brushRingEffect))
                        drawCircle(spineColor, radius = 6f, center = pt)
                    } else {
                        brushPath.reset()
                        val firstPt = toScreen(stroke.first().first, stroke.first().second)
                        brushPath.moveTo(firstPt.x, firstPt.y)
                        for (idx in 1 until stroke.size) {
                            val pt = toScreen(stroke[idx].first, stroke[idx].second)
                            brushPath.lineTo(pt.x, pt.y)
                        }
                        drawPath(path = brushPath, color = washColor, style = outerStroke)
                        drawPath(path = brushPath, color = coreColor, style = innerStroke)
                        drawPath(path = brushPath, color = spineColor, style = spineStroke)
                    }
                }
            }

            // 1. Offline / backdrop topographic grid
            val step = 64f
            var gx = (-(centerWX % step)).toFloat()
            while (gx < size.width) {
                drawLine(gridColor, Offset(gx, 0f), Offset(gx, size.height), strokeWidth = 1f)
                gx += step
            }
            var gy = (-(centerWY % step)).toFloat()
            while (gy < size.height) {
                drawLine(gridColor, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
                gy += step
            }

            // 2. Render cached/online OpenStreetMap tiles scaled cleanly to current fractional zoom
            val drawTilePxInt = ceil(renderedTilePx).toInt().coerceAtLeast(1) + 1
            val drawMinX = floor((centerWX - halfW) / renderedTilePx).toInt()
            val drawMaxX = minOf(floor((centerWX + halfW) / renderedTilePx).toInt(), drawMinX + 14)
            val drawMinY = floor((centerWY - halfH) / renderedTilePx).toInt().coerceIn(0, tileCountPerAxis - 1)
            val drawMaxY = minOf(
                floor((centerWY + halfH) / renderedTilePx).toInt(),
                drawMinY + 14
            ).coerceIn(drawMinY, tileCountPerAxis - 1)
            for (tx in drawMinX..drawMaxX) {
                for (ty in drawMinY..drawMaxY) {
                    val key = "$tileZoom/$tx/$ty"
                    val img = tileCache[key] ?: OsmTileLoader.getMemCached(tileZoom, tx, ty) ?: continue
                    val screenLeft = (tx * renderedTilePx - centerWX + halfW).toInt()
                    val screenTop = (ty * renderedTilePx - centerWY + halfH).toInt()
                    drawImage(
                        image = img,
                        dstOffset = IntOffset(screenLeft, screenTop),
                        dstSize = IntSize(drawTilePxInt, drawTilePxInt),
                        alpha = if (isDarkTheme) 0.78f else 0.96f
                    )
                }
            }

            // 3. Draw blacklisted icy / blocked roads & painted BRUSH territories
            icyRoads.forEach { road ->
                if (!road.isActive) return@forEach
                val brushStrokes = if (road.zoneType == "BRUSH" || road.zonePointsJson.isNotBlank()) {
                    RoadRoutingEngine.decodeBrushStrokes(road.zonePointsJson)
                } else emptyList()

                if (brushStrokes.isNotEmpty()) {
                    drawBrushZoneStrokes(
                        strokes = brushStrokes,
                        radiusMeters = road.brushRadiusMeters,
                        washColor = Color(0xFF0284C7).copy(alpha = 0.26f),
                        coreColor = Color(0xFFDC2626).copy(alpha = 0.34f),
                        spineColor = Color(0xFF0284C7)
                    )
                } else {
                    val latA = road.latA
                    val lngA = road.lngA
                    val latB = road.latB
                    val lngB = road.lngB
                    if (latA != null && lngA != null && latB != null && lngB != null &&
                        AddressNormalizer.isValidCoordinatePair(latA, lngA) &&
                        AddressNormalizer.isValidCoordinatePair(latB, lngB)
                    ) {
                        val pA = toScreen(latA, lngA)
                        val pB = toScreen(latB, lngB)
                        drawLine(
                            color = Color(0xFF0284C7),
                            start = pA,
                            end = pB,
                            strokeWidth = 8f,
                            cap = StrokeCap.Round,
                            pathEffect = icyDashEffect
                        )
                    }
                }
            }

            // 3b. Draw in-progress draft brush territories + active finger stroke
            if (zoneDrawMode) {
                if (draftBrushStrokes.isNotEmpty()) {
                    drawBrushZoneStrokes(
                        strokes = draftBrushStrokes,
                        radiusMeters = brushRadiusMeters,
                        washColor = Color(0xFFE11D48).copy(alpha = 0.28f),
                        coreColor = Color(0xFF0284C7).copy(alpha = 0.42f),
                        spineColor = Color(0xFFDC2626)
                    )
                }
                if (activeBrushStroke.isNotEmpty()) {
                    drawBrushZoneStrokes(
                        strokes = listOf(activeBrushStroke),
                        radiusMeters = brushRadiusMeters,
                        washColor = Color(0xFFE11D48).copy(alpha = 0.32f),
                        coreColor = Color(0xFFDC2626).copy(alpha = 0.50f),
                        spineColor = Color.White
                    )
                }
            }

            // 4. Draw optimized road polyline if available, else connect ordered stops
            val validPolyline = routePolyline.filter {
                AddressNormalizer.isValidCoordinatePair(it.first, it.second)
            }
            val routePoints = if (validPolyline.size >= 2) {
                validPolyline.map { (lat, lng) -> toScreen(lat, lng) }
            } else {
                buildList {
                    if (startLat != null && startLng != null &&
                        AddressNormalizer.isValidCoordinatePair(startLat, startLng)
                    ) {
                        add(toScreen(startLat, startLng))
                    }
                    stops.asSequence()
                        .filter { it.stop.isAddressFound && it.stop.latitude != null && it.stop.longitude != null }
                        .sortedBy { it.stop.orderIndex }
                        .forEach { item ->
                            val lat = item.stop.latitude
                            val lng = item.stop.longitude
                            if (lat != null && lng != null && AddressNormalizer.isValidCoordinatePair(lat, lng)) {
                                add(toScreen(lat, lng))
                            }
                        }
                    if (endLat != null && endLng != null &&
                        AddressNormalizer.isValidCoordinatePair(endLat, endLng)
                    ) {
                        add(toScreen(endLat, endLng))
                    }
                }
            }

            if (routePoints.size >= 2) {
                routePath.reset()
                routePath.moveTo(routePoints.first().x, routePoints.first().y)
                for (i in 1 until routePoints.size) {
                    routePath.lineTo(routePoints[i].x, routePoints[i].y)
                }
                drawPath(
                    path = routePath,
                    color = primaryGreen.copy(alpha = 0.32f),
                    style = routeOuterStroke
                )
                drawPath(
                    path = routePath,
                    color = primaryGreen,
                    style = routeInnerStroke
                )
            }

            // 5. Draw Start & End markers
            if (startLat != null && startLng != null &&
                AddressNormalizer.isValidCoordinatePair(startLat, startLng)
            ) {
                val sp = toScreen(startLat, startLng)
                drawCircle(Color(0xFF059669), radius = 14f, center = sp)
                drawCircle(Color.White, radius = 6f, center = sp)
            }
            if (endLat != null && endLng != null &&
                AddressNormalizer.isValidCoordinatePair(endLat, endLng)
            ) {
                val ep = toScreen(endLat, endLng)
                drawCircle(Color(0xFF334155), radius = 14f, center = ep)
                drawCircle(Color.White, radius = 6f, center = ep)
            }

            // 6. Draw Stop Pins
            stops.forEach { item ->
                val lat = item.stop.latitude ?: return@forEach
                val lng = item.stop.longitude ?: return@forEach
                if (!AddressNormalizer.isValidCoordinatePair(lat, lng)) return@forEach
                val pos = toScreen(lat, lng)
                val isActive = activeStopId != null && item.stop.id == activeStopId
                if (isActive) {
                    drawCircle(primaryGreen.copy(alpha = 0.30f), radius = 32f, center = pos)
                }
                val pinColor = when {
                    !item.stop.isAddressFound -> Color(0xFFDC2626)
                    item.stop.isDelivered -> Color(0xFF6B7280)
                    else -> primaryGreen
                }
                drawCircle(Color.White, radius = if (isActive) 21f else 18f, center = pos)
                drawCircle(pinColor, radius = if (isActive) 16f else 14f, center = pos)
            }

            // 7. Draw Courier GPS User Location dot
            if (userLocation != null &&
                AddressNormalizer.isValidCoordinatePair(userLocation.latitude, userLocation.longitude)
            ) {
                val up = toScreen(userLocation.latitude, userLocation.longitude)
                drawCircle(Color(0xFF2563EB).copy(alpha = 0.25f), radius = 26f, center = up)
                drawCircle(Color.White, radius = 12f, center = up)
                drawCircle(Color(0xFF2563EB), radius = 9f, center = up)
            }

            // 8. Draw Picker Pin if in Picker Mode
            if (pickerMode && pickedLat != null && pickedLng != null &&
                AddressNormalizer.isValidCoordinatePair(pickedLat, pickedLng)
            ) {
                val pp = toScreen(pickedLat, pickedLng)
                drawCircle(Color(0xFFD97706).copy(alpha = 0.28f), radius = 32f, center = pp)
                drawCircle(Color.White, radius = 16f, center = pp)
                drawCircle(Color(0xFFD97706), radius = 12f, center = pp)
            }

            // 9. Live Brush Footprint Ring (follows finger while drawing or shows size preview at center)
            if (zoneDrawMode) {
                val brushPreviewRadiusPx = (brushRadiusMeters / metersPerPx).toFloat().coerceIn(10f, 640f)
                val ringCenter = activeBrushFingerPos ?: Offset(halfW, halfH)
                drawCircle(
                    color = Color(0xFFE11D48).copy(alpha = if (activeBrushFingerPos != null) 0.22f else 0.12f),
                    radius = brushPreviewRadiusPx,
                    center = ringCenter
                )
                drawCircle(
                    color = Color(0xFFDC2626),
                    radius = brushPreviewRadiusPx,
                    center = ringCenter,
                    style = Stroke(width = 3f, pathEffect = brushRingEffect)
                )
                if (activeBrushFingerPos == null) {
                    drawCircle(
                        color = Color(0xFFDC2626).copy(alpha = 0.65f),
                        radius = 4f,
                        center = ringCenter
                    )
                }
            }
        }

        // Top-left status pill
        val zoomDisplay = zoomLevel.roundToInt()
        Surface(
            color = labelBgColor,
            shape = RoundedCornerShape(12.dp),
            tonalElevation = 2.dp,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp)
        ) {
            Text(
                text = when {
                    zoneDrawMode && isBrushToolActive ->
                        "Pennello ${brushRadiusMeters.roundToInt()}m • Disegna con 1 dito"
                    zoneDrawMode ->
                        "Sposta / pizzica per navigare • Zoom $zoomDisplay"
                    pickerMode ->
                        "Tocca per pin • Pizzica zoom ($zoomDisplay)"
                    isOnline ->
                        "Mappa • Zoom $zoomDisplay (pizzica)"
                    else ->
                        "Mappa Offline • Zoom $zoomDisplay"
                },
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Top-right stacked Map Controls: "Centra su di me" above Zoom + / -
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("map_center_user_button")
            ) {
                IconButton(
                    onClick = {
                        sfx.playSfx(WayStoneSfx.NAV_SELECT)
                        userHasPanned = true
                        onCenterOnUserRequest()
                        userLocation?.let {
                            centerLat = it.latitude
                            centerLng = it.longitude
                            zoomLevel = 15.0
                        }
                    }
                ) {
                    WayStoneArtIcon(
                        icon = WayStoneIcon.GPS,
                        contentDescription = stringResource(R.string.center_on_me_cd),
                        modifier = Modifier.size(30.dp)
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shadowElevation = 4.dp
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(
                        onClick = {
                            sfx.playSfx(WayStoneSfx.SOFT_POP)
                            zoomLevel = (zoomLevel + 1.0).coerceAtMost(MAX_ZOOM_LEVEL)
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("map_zoom_in_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = stringResource(R.string.zoom_in_cd)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(28.dp)
                            .height(1.dp)
                            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                    )
                    IconButton(
                        onClick = {
                            sfx.playSfx(WayStoneSfx.SOFT_POP)
                            zoomLevel = (zoomLevel - 1.0).coerceAtLeast(MIN_ZOOM_LEVEL)
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("map_zoom_out_button")
                    ) {
                        Icon(
                            imageVector = AppIcons.Remove,
                            contentDescription = stringResource(R.string.zoom_out_cd)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MapPinPickerDialog(
    stop: DeliveryStopEntity,
    userLocation: UserCoordinates?,
    isOnline: Boolean,
    isDarkTheme: Boolean,
    onCenterOnUserRequest: () -> Unit,
    onConfirmCoordinates: (Double, Double, String) -> Unit,
    onDismiss: () -> Unit,
    scanImagePath: String = stop.scanImagePath,
    onInspectScanImage: (() -> Unit)? = null,
    onSearchAddress: (suspend (String) -> List<AddressLookupCandidate>)? = null
) {
    var pickedLat by remember {
        mutableDoubleStateOf(stop.latitude ?: userLocation?.latitude ?: 45.0703)
    }
    var pickedLng by remember {
        mutableDoubleStateOf(stop.longitude ?: userLocation?.longitude ?: 7.6869)
    }
    var focusTrigger by remember { mutableStateOf(0) }
    var addressInput by remember(stop.id, stop.address) {
        mutableStateOf(if (AddressNormalizer.isPlaceholderAddress(stop.address)) "" else stop.address)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 26.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 780.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 6.dp)
                    ) {
                        if (scanImagePath.isNotBlank() && onInspectScanImage != null) {
                            ScanImageThumbnailBadge(
                                imagePath = scanImagePath,
                                onClick = onInspectScanImage,
                                size = 48.dp,
                                modifier = Modifier
                                    .padding(end = 10.dp)
                                    .testTag("map_pin_scan_thumb")
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Posiziona fermata su mappa",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = stop.address,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (stop.isAddressFound) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("map_pin_close_button")
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Chiudi")
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        RealTimeAddressField(
                            value = addressInput,
                            onValueChange = { addressInput = it },
                            onSearchAddress = onSearchAddress,
                            onCandidateSelected = { candidate ->
                                pickedLat = candidate.latitude
                                pickedLng = candidate.longitude
                                focusTrigger++
                            },
                            isOnline = isOnline,
                            label = "Indirizzo (salvato per consegne future)",
                            placeholder = "Es. Via Roma 12, Torino",
                            testTagPrefix = "map_pin_address",
                            fieldTestTag = "map_pin_address_input"
                        )

                        InAppMapPreview(
                            stops = emptyList(),
                            icyRoads = emptyList(),
                            startLat = null,
                            startLng = null,
                            endLat = null,
                            endLng = null,
                            userLocation = userLocation,
                            isOnline = isOnline,
                            isDarkTheme = isDarkTheme,
                            onCenterOnUserRequest = onCenterOnUserRequest,
                            pickerMode = true,
                            pickedLat = pickedLat,
                            pickedLng = pickedLng,
                            pickerFocusTrigger = focusTrigger,
                            onMapTapCoordinates = { lat, lng ->
                                pickedLat = lat
                                pickedLng = lng
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 210.dp, max = 285.dp)
                                .height(260.dp)
                        )

                        Text(
                            text = "Coordinate selezionate: ${String.format(Locale.US, "%.5f, %.5f", pickedLat, pickedLng)} • Salvate automaticamente nell'archivio locale.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 18.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Text("Annulla", softWrap = false)
                        }
                        Button(
                            onClick = {
                                val finalAddress = addressInput.trim().ifBlank { stop.address }
                                onConfirmCoordinates(pickedLat, pickedLng, finalAddress)
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1.4f)
                                .height(48.dp)
                                .testTag("confirm_map_pin_button")
                        ) {
                            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("OK, Conferma", fontSize = 14.sp, softWrap = false)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BlockedZoneDrawDialog(
    icyRoads: List<IcyRoadEntity>,
    userLocation: UserCoordinates?,
    isOnline: Boolean,
    isDarkTheme: Boolean,
    onCenterOnUserRequest: () -> Unit,
    onSaveZone: (strokes: List<List<Pair<Double, Double>>>, brushRadiusMeters: Double, notes: String) -> Unit,
    onDismiss: () -> Unit
) {
    val sfx = LocalWayStoneSound.current
    val draftStrokes = remember { mutableStateListOf<List<Pair<Double, Double>>>() }
    var isBrushToolActive by remember { mutableStateOf(true) }
    var brushRadiusFloat by remember { mutableFloatStateOf(110f) }
    var zoneNotes by remember { mutableStateOf("") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 24.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 820.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 6.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Disegna zona da evitare",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Evidenzia strade o interi territori anche lontani da indirizzi.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("draw_zone_close_button")
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Chiudi")
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        // Mode switcher + Undo / Clear bar
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (isBrushToolActive) {
                                Button(
                                    onClick = {
                                        sfx.playSfx(WayStoneSfx.SOFT_POP)
                                        isBrushToolActive = true
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("draw_mode_brush_button")
                                ) {
                                    Icon(AppIcons.Brush, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Pennello", fontSize = 13.sp, softWrap = false, fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = {
                                        sfx.playSfx(WayStoneSfx.SOFT_POP)
                                        isBrushToolActive = false
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("draw_mode_pan_button")
                                ) {
                                    Icon(AppIcons.PanTool, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Sposta", fontSize = 13.sp, softWrap = false)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = {
                                        sfx.playSfx(WayStoneSfx.SOFT_POP)
                                        isBrushToolActive = true
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("draw_mode_brush_button")
                                ) {
                                    Icon(AppIcons.Brush, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Pennello", fontSize = 13.sp, softWrap = false)
                                }
                                Button(
                                    onClick = {
                                        sfx.playSfx(WayStoneSfx.SOFT_POP)
                                        isBrushToolActive = false
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("draw_mode_pan_button")
                                ) {
                                    Icon(AppIcons.PanTool, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Sposta", fontSize = 13.sp, softWrap = false, fontWeight = FontWeight.Bold)
                                }
                            }

                            FilledTonalButton(
                                onClick = {
                                    if (draftStrokes.isNotEmpty()) {
                                        sfx.playSfx(WayStoneSfx.SOFT_POP)
                                        draftStrokes.removeAt(draftStrokes.lastIndex)
                                    }
                                },
                                enabled = draftStrokes.isNotEmpty(),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("draw_zone_undo_button")
                            ) {
                                Icon(AppIcons.Undo, contentDescription = "Annulla ultimo tratto", modifier = Modifier.size(18.dp))
                            }

                            FilledTonalButton(
                                onClick = {
                                    if (draftStrokes.isNotEmpty()) {
                                        sfx.playSfx(WayStoneSfx.SOFT_POP)
                                        draftStrokes.clear()
                                    }
                                },
                                enabled = draftStrokes.isNotEmpty(),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("draw_zone_clear_button")
                            ) {
                                Icon(Icons.Filled.Delete, contentDescription = "Pulisci disegno", modifier = Modifier.size(18.dp))
                            }
                        }

                        // Interactive drawing map canvas
                        InAppMapPreview(
                            stops = emptyList(),
                            icyRoads = icyRoads,
                            startLat = null,
                            startLng = null,
                            endLat = null,
                            endLng = null,
                            userLocation = userLocation,
                            isOnline = isOnline,
                            isDarkTheme = isDarkTheme,
                            onCenterOnUserRequest = onCenterOnUserRequest,
                            zoneDrawMode = true,
                            isBrushToolActive = isBrushToolActive,
                            brushRadiusMeters = brushRadiusFloat.toDouble(),
                            draftBrushStrokes = draftStrokes.toList(),
                            onDraftStrokeComplete = { stroke ->
                                if (stroke.isNotEmpty()) {
                                    draftStrokes.add(stroke)
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(250.dp)
                                .testTag("draw_zone_map_canvas")
                        )

                        // Adjustable Brush Size & Optional Name
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Dimensione pennello",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Raggio ${brushRadiusFloat.roundToInt()} m (${(brushRadiusFloat * 2).roundToInt()} m)",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.testTag("draw_zone_brush_size_label")
                            )
                        }
                        Slider(
                            value = brushRadiusFloat,
                            onValueChange = { brushRadiusFloat = it },
                            valueRange = 30f..400f,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("draw_zone_brush_slider")
                        )
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("30 m (vicolo)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("400 m (intera zona)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                        androidx.compose.material3.OutlinedTextField(
                            value = zoneNotes,
                            onValueChange = { zoneNotes = it },
                            label = { Text("Nome o motivo blocco (opzionale)") },
                            placeholder = { Text("Es. Ghiaccio bosco, frana, ponte chiuso") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("draw_zone_notes_input")
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 18.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Text("Annulla", softWrap = false)
                        }
                        Button(
                            onClick = {
                                sfx.playSfx(WayStoneSfx.DELIVERY_DING)
                                onSaveZone(
                                    draftStrokes.toList(),
                                    brushRadiusFloat.toDouble(),
                                    zoneNotes
                                )
                            },
                            enabled = draftStrokes.isNotEmpty(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1.4f)
                                .height(48.dp)
                                .testTag("save_drawn_zone_button")
                        ) {
                            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (draftStrokes.isEmpty()) "Disegna prima" else "Salva area (${draftStrokes.size})",
                                fontSize = 14.sp,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}
