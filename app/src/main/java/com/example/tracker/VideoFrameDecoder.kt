package com.example.tracker

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.LruCache
import com.example.models.VideoMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Thread-safe, frame-accurate video decoder with LRU memory cache and 4K-safe scaling.
 */
class VideoFrameDecoder(private val context: Context) {

    private var retriever: MediaMetadataRetriever? = null
    private var currentMetadata: VideoMetadata? = null
    private val decodeMutex = Mutex()

    // Memory-bounded LRU cache (~36 MB max) to prevent OOM on 4K clips
    private val frameCache = object : LruCache<Int, Bitmap>(36 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap): Int {
            return (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    suspend fun openVideo(uri: Uri): Result<VideoMetadata> = withContext(Dispatchers.IO) {
        decodeMutex.withLock {
            runCatching {
                releaseInternal()

                val mmr = MediaMetadataRetriever()
                mmr.setDataSource(context, uri)
                retriever = mmr

                val rawWidth = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1280
                val rawHeight = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 720
                val rotation = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                val durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 1000L

                val (dispW, dispH) = if (rotation == 90 || rotation == 270) {
                    rawHeight to rawWidth
                } else {
                    rawWidth to rawHeight
                }

                var detectedFps = extractFpsViaExtractor(uri)
                if (detectedFps <= 1f) {
                    val frameCountMeta = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull()
                    } else null
                    detectedFps = if (frameCountMeta != null && durationMs > 0L) {
                        (frameCountMeta * 1000f / durationMs.toFloat()).coerceIn(12f, 120f)
                    } else {
                        24f
                    }
                }

                val frameCountFromMeta = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull()
                } else null

                val totalFrames = (frameCountFromMeta ?: ((durationMs / 1000f) * detectedFps).roundToInt())
                    .coerceAtLeast(1)

                val meta = VideoMetadata(
                    uri = uri,
                    displayName = queryDisplayName(uri),
                    width = dispW.coerceAtLeast(1),
                    height = dispH.coerceAtLeast(1),
                    fps = detectedFps,
                    durationMs = durationMs.coerceAtLeast(1L),
                    totalFrames = totalFrames,
                    rotationDegrees = rotation
                )
                currentMetadata = meta
                meta
            }
        }
    }

    /**
     * Decodes a specific frame index accurately.
     * For 4K+ clips, bounds max decoded dimension to [maxDecodeWidth] to guarantee smooth memory footprint.
     */
    suspend fun getFrame(frameIndex: Int, maxDecodeWidth: Int = 1600): Bitmap? = withContext(Dispatchers.IO) {
        val meta = currentMetadata ?: return@withContext null
        val clampedFrame = frameIndex.coerceIn(0, meta.totalFrames - 1)

        frameCache.get(clampedFrame)?.let { cached ->
            if (!cached.isRecycled) return@withContext cached
        }

        decodeMutex.withLock {
            frameCache.get(clampedFrame)?.let { cached ->
                if (!cached.isRecycled) return@withLock cached
            }

            val mmr = retriever ?: return@withLock null
            val rawBitmap: Bitmap? = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && meta.width <= maxDecodeWidth) {
                    mmr.getFrameAtIndex(clampedFrame)
                } else {
                    val frameTimeUs = ((clampedFrame.toDouble() / meta.fps.toDouble()) * 1_000_000.0)
                        .roundToLong()
                        .coerceIn(0L, (meta.durationMs * 1000L).coerceAtLeast(0L))
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && meta.width > maxDecodeWidth) {
                        val scale = maxDecodeWidth.toFloat() / meta.width.toFloat()
                        val targetW = maxDecodeWidth
                        val targetH = (meta.height * scale).roundToInt().coerceAtLeast(1)
                        mmr.getScaledFrameAtTime(
                            frameTimeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST,
                            targetW,
                            targetH
                        )
                    } else {
                        mmr.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    }
                }
            } catch (_: Throwable) {
                val frameTimeUs = ((clampedFrame.toDouble() / meta.fps.toDouble()) * 1_000_000.0).roundToLong()
                runCatching { mmr.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST) }.getOrNull()
            }

            val normalized = rawBitmap?.let { bmp ->
                val maxDim = max(bmp.width, bmp.height)
                if (maxDim > maxDecodeWidth) {
                    val s = maxDecodeWidth.toFloat() / maxDim.toFloat()
                    val nw = (bmp.width * s).roundToInt().coerceAtLeast(1)
                    val nh = (bmp.height * s).roundToInt().coerceAtLeast(1)
                    val scaled = Bitmap.createScaledBitmap(bmp, nw, nh, true)
                    if (scaled !== bmp) bmp.recycle()
                    scaled
                } else {
                    bmp
                }
            }

            if (normalized != null) {
                frameCache.put(clampedFrame, normalized)
            }
            normalized
        }
    }

    fun getCachedFrame(frameIndex: Int): Bitmap? {
        val bmp = frameCache.get(frameIndex) ?: return null
        return if (bmp.isRecycled) null else bmp
    }

    fun clearCache() {
        frameCache.evictAll()
    }

    fun release() {
        releaseInternal()
    }

    private fun releaseInternal() {
        frameCache.evictAll()
        runCatching { retriever?.release() }
        retriever = null
        currentMetadata = null
    }

    private fun extractFpsViaExtractor(uri: Uri): Float {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("video/")) {
                    if (fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        val fps = try {
                            fmt.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat()
                        } catch (_: ClassCastException) {
                            fmt.getFloat(MediaFormat.KEY_FRAME_RATE)
                        }
                        if (fps > 1f) return fps.coerceIn(1f, 240f)
                    }
                }
            }
            24f
        } catch (_: Throwable) {
            24f
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun queryDisplayName(uri: Uri): String {
        if (uri.scheme == "file") {
            return uri.lastPathSegment ?: "clip.mp4"
        }
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "clip.mp4"
    }
}
