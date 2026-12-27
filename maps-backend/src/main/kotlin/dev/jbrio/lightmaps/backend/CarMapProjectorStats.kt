package dev.jbrio.lightmaps.backend

import java.util.Locale

/** Snapshot of projected-map work used for frame-cadence and JPEG-size checks. */
internal data class CarProjectionMetrics(
    val observedFrames: Long,
    val publishedFrames: Long,
    val encodedFrames: Long,
    val unchangedFrames: Long,
    val pacedFrames: Long,
    val inactiveFrames: Long,
    val encodedBytes: Long,
    val maxFrameBytes: Int,
    val pixelWorkSamples: Long,
    val pixelWorkNanos: Long,
    val maxPixelWorkNanos: Long,
    val jpegWorkSamples: Long,
    val jpegWorkNanos: Long,
    val maxJpegWorkNanos: Long,
    val idlePauses: Long,
    val activeMs: Long,
    val viewport: String,
) {
    val averageFrameBytes: Int
        get() = if (encodedFrames > 0) (encodedBytes / encodedFrames).toInt() else 0

    val encodedFps: Double
        get() = if (activeMs > 0) encodedFrames * 1000.0 / activeMs else 0.0

    val publishedFps: Double
        get() = if (activeMs > 0) publishedFrames * 1000.0 / activeMs else 0.0

    val averagePixelWorkMs: Double
        get() = if (pixelWorkSamples > 0) pixelWorkNanos / pixelWorkSamples / 1_000_000.0 else 0.0

    val maxPixelWorkMs: Double
        get() = maxPixelWorkNanos / 1_000_000.0

    val averageJpegWorkMs: Double
        get() = if (jpegWorkSamples > 0) jpegWorkNanos / jpegWorkSamples / 1_000_000.0 else 0.0

    val maxJpegWorkMs: Double
        get() = maxJpegWorkNanos / 1_000_000.0

    fun summary(): String = String.format(
        Locale.US,
        "observed=%d published=%d encoded=%d unchanged=%d paced=%d inactive=%d bytes=%d avg=%d max=%d encodedFps=%.2f publishedFps=%.2f pixelAvgMs=%.2f pixelMaxMs=%.2f jpegAvgMs=%.2f jpegMaxMs=%.2f idlePauses=%d activeMs=%d viewport=%s",
        observedFrames,
        publishedFrames,
        encodedFrames,
        unchangedFrames,
        pacedFrames,
        inactiveFrames,
        encodedBytes,
        averageFrameBytes,
        maxFrameBytes,
        encodedFps,
        publishedFps,
        averagePixelWorkMs,
        maxPixelWorkMs,
        averageJpegWorkMs,
        maxJpegWorkMs,
        idlePauses,
        activeMs,
        viewport,
    )
}

/**
 * Thread-safe counters for one projector run. Only frame counts, sizes and the
 * normalized viewport are recorded; no location or user content is included.
 */
internal class CarMapProjectorStats(private val clock: () -> Long) {
    private var activeSinceMs: Long? = null
    private var accumulatedActiveMs = 0L
    private var observedFrames = 0L
    private var publishedFrames = 0L
    private var encodedFrames = 0L
    private var unchangedFrames = 0L
    private var pacedFrames = 0L
    private var inactiveFrames = 0L
    private var encodedBytes = 0L
    private var maxFrameBytes = 0
    private var pixelWorkSamples = 0L
    private var pixelWorkNanos = 0L
    private var maxPixelWorkNanos = 0L
    private var jpegWorkSamples = 0L
    private var jpegWorkNanos = 0L
    private var maxJpegWorkNanos = 0L
    private var idlePauses = 0L
    private var viewport = "unset"

    @Synchronized
    fun start() {
        accumulatedActiveMs = 0L
        activeSinceMs = clock()
        observedFrames = 0L
        publishedFrames = 0L
        encodedFrames = 0L
        unchangedFrames = 0L
        pacedFrames = 0L
        inactiveFrames = 0L
        encodedBytes = 0L
        maxFrameBytes = 0
        pixelWorkSamples = 0L
        pixelWorkNanos = 0L
        maxPixelWorkNanos = 0L
        jpegWorkSamples = 0L
        jpegWorkNanos = 0L
        maxJpegWorkNanos = 0L
        idlePauses = 0L
        viewport = "unset"
    }

    @Synchronized
    fun stop() {
        val started = activeSinceMs ?: return
        accumulatedActiveMs += (clock() - started).coerceAtLeast(0L)
        activeSinceMs = null
    }

    @Synchronized
    fun observed() {
        observedFrames++
    }

    @Synchronized
    fun published() {
        publishedFrames++
    }

    @Synchronized
    fun encoded(bytes: Int) {
        encodedFrames++
        encodedBytes += bytes.coerceAtLeast(0)
        if (bytes > maxFrameBytes) maxFrameBytes = bytes
    }

    @Synchronized
    fun pixelWork(nanos: Long) {
        val duration = nanos.coerceAtLeast(0L)
        pixelWorkSamples++
        pixelWorkNanos += duration
        if (duration > maxPixelWorkNanos) maxPixelWorkNanos = duration
    }

    @Synchronized
    fun jpegWork(nanos: Long) {
        val duration = nanos.coerceAtLeast(0L)
        jpegWorkSamples++
        jpegWorkNanos += duration
        if (duration > maxJpegWorkNanos) maxJpegWorkNanos = duration
    }

    @Synchronized
    fun unchanged() {
        unchangedFrames++
    }

    @Synchronized
    fun paced() {
        pacedFrames++
    }

    @Synchronized
    fun inactive() {
        inactiveFrames++
    }

    @Synchronized
    fun idlePause() {
        idlePauses++
    }

    @Synchronized
    fun viewport(left: Float, top: Float, right: Float, bottom: Float) {
        viewport = String.format(Locale.US, "%.3f,%.3f,%.3f,%.3f", left, top, right, bottom)
    }

    @Synchronized
    fun snapshot(): CarProjectionMetrics {
        val activeMs = accumulatedActiveMs +
            (activeSinceMs?.let { (clock() - it).coerceAtLeast(0L) } ?: 0L)
        return CarProjectionMetrics(
            observedFrames = observedFrames,
            publishedFrames = publishedFrames,
            encodedFrames = encodedFrames,
            unchangedFrames = unchangedFrames,
            pacedFrames = pacedFrames,
            inactiveFrames = inactiveFrames,
            encodedBytes = encodedBytes,
            maxFrameBytes = maxFrameBytes,
            pixelWorkSamples = pixelWorkSamples,
            pixelWorkNanos = pixelWorkNanos,
            maxPixelWorkNanos = maxPixelWorkNanos,
            jpegWorkSamples = jpegWorkSamples,
            jpegWorkNanos = jpegWorkNanos,
            maxJpegWorkNanos = maxJpegWorkNanos,
            idlePauses = idlePauses,
            activeMs = activeMs,
            viewport = viewport,
        )
    }
}
