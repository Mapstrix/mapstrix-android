package com.mapstrix.maps

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import kotlin.math.abs
import kotlin.math.max

/** Stops a running operation, like Mapbox's `Cancelable`. */
fun interface Cancelable {
    fun cancel()
}

/** Which style and zoom levels to download, like Mapbox's `TilesetDescriptorOptions`. */
class TilesetDescriptorOptions private constructor(val styleURI: String, val minZoom: Int, val maxZoom: Int) {
    class Builder {
        private var styleURI = Style.STANDARD
        private var minZoom = 0
        private var maxZoom = MAX_ZOOM
        fun styleURI(value: String) = apply { styleURI = value }
        fun minZoom(value: Int) = apply { minZoom = value }
        /** Up to 15, the most detailed tiles there are: closer zooms are drawn from those. */
        fun maxZoom(value: Int) = apply { maxZoom = value }
        fun build(): TilesetDescriptorOptions {
            require(minZoom in 0..maxZoom) { "minZoom must be between 0 and maxZoom" }
            return TilesetDescriptorOptions(styleURI, minZoom, minOf(maxZoom, MAX_ZOOM))
        }
    }

    internal companion object {
        const val MAX_ZOOM = 15
    }
}

/** Made by [OfflineManager.createTilesetDescriptor]. */
class TilesetDescriptor internal constructor(internal val options: TilesetDescriptorOptions)

/** What to download, like Mapbox's `TileRegionLoadOptions`. The area is a bounding box. */
class TileRegionLoadOptions private constructor(
    val bounds: CoordinateBounds,
    val descriptors: List<TilesetDescriptor>,
    val metadata: String?,
) {
    class Builder {
        private var bounds: CoordinateBounds? = null
        private var descriptors: List<TilesetDescriptor> = emptyList()
        private var metadata: String? = null
        fun bounds(value: CoordinateBounds) = apply { bounds = value }
        /** One per style. Styles share tiles, so light and dark together take barely more space than one. */
        fun descriptors(value: List<TilesetDescriptor>) = apply { descriptors = value }
        /** Your own text, returned in [TileRegion.metadata]. */
        fun metadata(value: String?) = apply { metadata = value }
        fun build(): TileRegionLoadOptions {
            require(descriptors.isNotEmpty()) { "descriptors are required" }
            return TileRegionLoadOptions(requireNotNull(bounds) { "bounds are required" }, descriptors, metadata)
        }
    }
}

/** Download progress, like Mapbox's `TileRegionLoadProgress`. */
data class TileRegionLoadProgress(
    val completedResourceCount: Long,
    /** Grows at the start, until [isRequiredResourceCountPrecise]. */
    val requiredResourceCount: Long,
    /** Bytes stored for this region. */
    val completedResourceSize: Long,
    val isRequiredResourceCountPrecise: Boolean,
)

/** A downloaded (or partly downloaded) region, like Mapbox's `TileRegion`. */
data class TileRegion(
    val id: String,
    val completedResourceCount: Long,
    val requiredResourceCount: Long,
    val completedResourceSize: Long,
    val isComplete: Boolean,
    val metadata: String?,
)

class TileRegionError(message: String, val isCanceled: Boolean = false) : Exception(message)

/**
 * Map areas stored on the device, like Mapbox's `TileStore`. A region holds everything the map needs there: tiles,
 * styles, fonts and icons. Maps use it by themselves when there is no connection. Callbacks run on the main thread.
 *
 * Downloads belong to the access token and base URL they were made with. After changing either, call
 * [loadTileRegion] again with the same id: it replaces the old download.
 */
class TileStore private constructor(context: Context) {
    private val context = context.applicationContext
    private val density = context.resources.displayMetrics.density
    private val main = Handler(Looper.getMainLooper())
    private val jobs = HashMap<String, Job>()
    private val manager by lazy { mapLibreOffline(this.context) }

    /**
     * Downloads a region, or continues one that was interrupted. Calling it with the same [id] and another area or
     * style replaces that region. Cancelling keeps what is already downloaded, so a later call carries on from there.
     *
     * [onError] reports problems that don't end the download, such as a lost connection: it resumes by itself.
     */
    @JvmOverloads
    fun loadTileRegion(
        id: String,
        options: TileRegionLoadOptions,
        onProgress: (TileRegionLoadProgress) -> Unit = {},
        onError: (TileRegionError) -> Unit = {},
        onFinished: (Result<TileRegion>) -> Unit = {},
    ): Cancelable {
        val job = Job(id, options, onProgress, onError, onFinished)
        onMain {
            jobs.remove(id)?.cancel()
            jobs[id] = job
            job.start()
        }
        return Cancelable { onMain { job.cancel() } }
    }

    fun getAllTileRegions(callback: (Result<List<TileRegion>>) -> Unit) = onMain {
        list({ callback(Result.failure(it)) }) { regions ->
            statuses(regions, { callback(Result.failure(it)) }) { all ->
                callback(Result.success(all.groupBy { it.first.tag!!.id }.map { (id, parts) -> tileRegion(id, parts) }))
            }
        }
    }

    fun getTileRegion(id: String, callback: (Result<TileRegion?>) -> Unit) =
        getAllTileRegions { result -> callback(result.map { all -> all.firstOrNull { it.id == id } }) }

    /** Deletes a region, stopping its download first. Tiles that other regions use are kept. */
    @JvmOverloads
    fun removeTileRegion(id: String, callback: (Result<Unit>) -> Unit = {}) = onMain {
        jobs.remove(id)?.cancel()
        list({ callback(Result.failure(it)) }) { regions ->
            delete(regions.filter { it.tag!!.id == id }, { callback(Result.failure(it)) }) { callback(Result.success(Unit)) }
        }
    }

    /** Makes maps check this region for newer data the next time they show it online. Unchanged tiles are not downloaded again. */
    @JvmOverloads
    fun invalidateTileRegion(id: String, callback: (Result<Unit>) -> Unit = {}) = onMain {
        list({ callback(Result.failure(it)) }) { regions ->
            val mine = regions.filter { it.tag!!.id == id }
            fun next(i: Int) {
                if (i == mine.size) return callback(Result.success(Unit))
                mine[i].invalidate(object : OfflineRegion.OfflineRegionInvalidateCallback {
                    override fun onInvalidate() = next(i + 1)
                    override fun onError(error: String) = callback(Result.failure(TileRegionError(error)))
                })
            }
            next(0)
        }
    }

    /** One running download. Styles load one after another, so each reuses the tiles the previous one stored. */
    private inner class Job(
        val id: String,
        val options: TileRegionLoadOptions,
        val onProgress: (TileRegionLoadProgress) -> Unit,
        val onError: (TileRegionError) -> Unit,
        val onFinished: (Result<TileRegion>) -> Unit,
    ) {
        private var done = false
        private val parts = ArrayList<OfflineRegion>()
        private val partStatus = ArrayList<PartStatus?>()

        fun start() {
            val wanted = try {
                options.descriptors.map { definition(it.options, options.bounds) }
            } catch (e: Exception) {
                return finish(Result.failure(e))
            }
            list(::fail) { regions ->
                if (done) return@list
                val mine = regions.filter { it.tag!!.id == id }.toMutableList()
                // Keep the parts that already match, so an interrupted download continues.
                val kept = wanted.map { def -> mine.firstOrNull { it.definition.matches(def) && it.tag!!.metadata == options.metadata }?.also(mine::remove) }
                delete(mine, ::fail) { create(wanted, kept, 0) }
            }
        }

        private fun create(wanted: List<OfflineTilePyramidRegionDefinition>, kept: List<OfflineRegion?>, i: Int) {
            if (done) return
            if (i == wanted.size) {
                partStatus.addAll(List(parts.size) { null })
                return download(0)
            }
            kept[i]?.let {
                parts += it
                return create(wanted, kept, i + 1)
            }
            manager.createOfflineRegion(wanted[i], Tag(id, options.metadata).toBytes(), object : org.maplibre.android.offline.OfflineManager.CreateOfflineRegionCallback {
                override fun onCreate(offlineRegion: OfflineRegion) {
                    parts += offlineRegion
                    create(wanted, kept, i + 1)
                }
                override fun onError(error: String) = fail(TileRegionError(error))
            })
        }

        private fun download(i: Int) {
            if (done) return
            if (i == parts.size) return finish(Result.success(tileRegion(id, parts.zip(partStatus.map { it!! }))))
            val region = parts[i]
            region.setObserver(object : OfflineRegion.OfflineRegionObserver {
                override fun onStatusChanged(status: OfflineRegionStatus) {
                    if (done || partStatus[i]?.complete == true) return
                    partStatus[i] = status.toPart()
                    onProgress(combine(partStatus))
                    if (status.isComplete) {
                        region.stop()
                        download(i + 1)
                    }
                }
                override fun onError(error: OfflineRegionError) {
                    if (!done) this@Job.onError(TileRegionError(error.message.ifBlank { error.reason }))
                }
                override fun mapboxTileCountLimitExceeded(limit: Long) = fail(TileRegionError("Tile limit of $limit reached"))
            })
            region.setDownloadState(OfflineRegion.STATE_ACTIVE)
        }

        fun cancel() = finish(Result.failure(TileRegionError("Canceled", isCanceled = true)))

        private fun fail(error: Throwable) = finish(Result.failure(error))

        private fun finish(result: Result<TileRegion>) {
            if (done) return
            done = true
            parts.forEach { it.stop() }
            if (jobs[id] === this) jobs.remove(id)
            onFinished(result)
        }
    }

    private fun definition(o: TilesetDescriptorOptions, b: CoordinateBounds) = OfflineTilePyramidRegionDefinition(
        Style.resolve(o.styleURI),
        LatLngBounds.from(b.northeast.latitude(), b.northeast.longitude(), b.southwest.latitude(), b.southwest.longitude()),
        o.minZoom.toDouble(), o.maxZoom.toDouble(), density,
    )

    private fun list(onError: (TileRegionError) -> Unit, onList: (List<OfflineRegion>) -> Unit) =
        manager.listOfflineRegions(object : org.maplibre.android.offline.OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) = onList(offlineRegions.orEmpty().filter { it.tag != null })
            override fun onError(error: String) = onError(TileRegionError(error))
        })

    private fun statuses(regions: List<OfflineRegion>, onError: (TileRegionError) -> Unit, onDone: (List<Pair<OfflineRegion, PartStatus>>) -> Unit) {
        val out = ArrayList<Pair<OfflineRegion, PartStatus>>()
        fun next(i: Int) {
            if (i == regions.size) return onDone(out)
            regions[i].getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
                override fun onStatus(status: OfflineRegionStatus?) {
                    out += regions[i] to (status?.toPart() ?: PartStatus())
                    next(i + 1)
                }
                override fun onError(error: String?) = onError(TileRegionError(error ?: "Can't read the region's status"))
            })
        }
        next(0)
    }

    private fun delete(regions: List<OfflineRegion>, onError: (TileRegionError) -> Unit, onDone: () -> Unit) {
        fun next(i: Int) {
            if (i == regions.size) return onDone()
            regions[i].delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                override fun onDelete() = next(i + 1)
                override fun onError(error: String) = onError(TileRegionError(error))
            })
        }
        next(0)
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    companion object {
        private var instance: TileStore? = null

        /** The device's tile store. Every call returns the same one. */
        @JvmStatic
        @Synchronized
        fun create(context: Context): TileStore = instance ?: TileStore(context).also { instance = it }
    }
}

/**
 * Offline settings, like Mapbox's `OfflineManager`, plus the map cache: maps keep recently viewed tiles on the device
 * by themselves (50 MB unless changed here), apart from the regions in [TileStore].
 */
class OfflineManager(context: Context) {
    private val context = context.applicationContext

    fun createTilesetDescriptor(options: TilesetDescriptorOptions) = TilesetDescriptor(options)

    /** Size of the cache of recently viewed map data, in bytes. Set it at every launch. 0 turns the cache off. */
    @JvmOverloads
    fun setMaximumAmbientCacheSize(bytes: Long, callback: (Result<Unit>) -> Unit = {}) = run(callback) { it.setMaximumAmbientCacheSize(bytes, this) }

    /** Empties the cache. Downloaded regions stay. */
    @JvmOverloads
    fun clearAmbientCache(callback: (Result<Unit>) -> Unit = {}) = run(callback) { it.clearAmbientCache(this) }

    /** Makes maps check cached data with the server before using it again. */
    @JvmOverloads
    fun invalidateAmbientCache(callback: (Result<Unit>) -> Unit = {}) = run(callback) { it.invalidateAmbientCache(this) }

    private fun run(
        callback: (Result<Unit>) -> Unit,
        block: org.maplibre.android.offline.OfflineManager.FileSourceCallback.(org.maplibre.android.offline.OfflineManager) -> Unit,
    ) {
        Handler(Looper.getMainLooper()).post {
            object : org.maplibre.android.offline.OfflineManager.FileSourceCallback {
                override fun onSuccess() = callback(Result.success(Unit))
                override fun onError(message: String) = callback(Result.failure(TileRegionError(message)))
            }.block(mapLibreOffline(context))
        }
    }
}

private fun mapLibreOffline(context: Context): org.maplibre.android.offline.OfflineManager {
    MapLibre.getInstance(context)
    return org.maplibre.android.offline.OfflineManager.getInstance(context)
}

/** What we store with each MapLibre region: the region id it belongs to and the app's metadata. */
private class Tag(val id: String, val metadata: String?) {
    fun toBytes(): ByteArray = JSONObject().put("mapstrixRegion", id).putOpt("metadata", metadata).toString().toByteArray()
}

private val OfflineRegion.tag: Tag?
    get() = runCatching { JSONObject(String(metadata)) }.getOrNull()
        ?.takeIf { it.has("mapstrixRegion") }
        ?.let { Tag(it.getString("mapstrixRegion"), if (it.has("metadata")) it.getString("metadata") else null) }

private fun OfflineRegion.stop() {
    setObserver(null)
    setDownloadState(OfflineRegion.STATE_INACTIVE)
}

private fun org.maplibre.android.offline.OfflineRegionDefinition.matches(o: OfflineTilePyramidRegionDefinition): Boolean {
    fun near(a: Double, b: Double) = abs(a - b) < 1e-6
    val a = bounds ?: return false
    val b = o.bounds ?: return false
    return styleURL == o.styleURL && near(minZoom, o.minZoom) && near(maxZoom, o.maxZoom) &&
        near(a.latitudeNorth, b.latitudeNorth) && near(a.latitudeSouth, b.latitudeSouth) &&
        near(a.longitudeEast, b.longitudeEast) && near(a.longitudeWest, b.longitudeWest)
}

/** Progress of one style of a region. */
internal data class PartStatus(
    val completed: Long = 0,
    val required: Long = 0,
    val size: Long = 0,
    val tileSize: Long = 0,
    val precise: Boolean = false,
    val complete: Boolean = false,
)

private fun OfflineRegionStatus.toPart() = PartStatus(
    completedResourceCount, requiredResourceCount, completedResourceSize, completedTileSize, isRequiredResourceCountPrecise, isComplete,
)

/**
 * Adds up a region's styles. Styles that have not started (null) are expected to need as much as the largest known
 * one, so progress never runs backwards. Their tiles are the same files, so those bytes count once.
 */
internal fun combine(parts: List<PartStatus?>): TileRegionLoadProgress {
    val known = parts.filterNotNull()
    val largest = known.maxOfOrNull { it.required } ?: 0
    return TileRegionLoadProgress(
        completedResourceCount = known.sumOf { it.completed },
        requiredResourceCount = known.sumOf { max(it.required, if (it.complete) 0 else largest) } + (parts.size - known.size) * largest,
        completedResourceSize = known.sumOf { it.size - it.tileSize } + (known.maxOfOrNull { it.tileSize } ?: 0),
        isRequiredResourceCountPrecise = known.any { it.precise },
    )
}

private fun tileRegion(id: String, parts: List<Pair<OfflineRegion, PartStatus>>): TileRegion {
    val total = combine(parts.map { it.second })
    return TileRegion(
        id, total.completedResourceCount, total.requiredResourceCount, total.completedResourceSize,
        isComplete = parts.all { it.second.complete }, metadata = parts.first().first.tag?.metadata,
    )
}
