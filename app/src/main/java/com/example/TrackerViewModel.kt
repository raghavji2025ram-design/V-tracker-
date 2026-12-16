package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.export.DataExporter
import com.example.export.LayerRenderer
import com.example.export.VideoExporter
import com.example.models.AttachedLayer
import com.example.models.AutoFrameSuggestion
import com.example.models.EngineSettings
import com.example.models.ExportStatus
import com.example.models.FramingAspect
import com.example.models.FramingSettings
import com.example.models.InspectorTab
import com.example.models.KeyframeData
import com.example.models.LayerType
import com.example.models.PlanarCorners
import com.example.models.SmoothingMethod
import com.example.models.TrackDirection
import com.example.models.TrackerInstance
import com.example.models.TrackingMode
import com.example.models.TrackingProgress
import com.example.models.TrackingStatus
import com.example.models.VideoMetadata
import com.example.models.nextTrackerColor
import com.example.tracker.CalibrationClipGenerator
import com.example.tracker.OpticalFlowTracker
import com.example.tracker.PathProcessor
import com.example.tracker.ProjectCheckpointStore
import com.example.tracker.SubjectDetector
import com.example.tracker.VideoFrameDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max

enum class HapticCue {
    FRAME_STEP,
    TRACKING_DONE,
    LOW_CONFIDENCE,
    MARKER_SET
}

data class EditorUiState(
    val metadata: VideoMetadata? = null,
    val currentFrame: Int = 0,
    val currentFrameBitmap: Bitmap? = null,
    val inFrame: Int = 0,
    val outFrame: Int = 0,
    val isPlaying: Boolean = false,
    val isLoadingClip: Boolean = false,
    val trackers: List<TrackerInstance> = emptyList(),
    val selectedTrackerId: String? = null,
    val selectedTrackDirection: TrackDirection = TrackDirection.FORWARD,
    val layers: List<AttachedLayer> = emptyList(),
    val selectedLayerId: String? = null,
    val selectedTab: InspectorTab = InspectorTab.TRACKER,
    val isInspectorExpanded: Boolean = false,
    val framing: FramingSettings = FramingSettings(),
    val settings: EngineSettings = EngineSettings(),
    val trackingStatus: TrackingStatus = TrackingStatus.Idle,
    val exportStatus: ExportStatus = ExportStatus.Idle,
    val zoomScale: Float = 1f,
    val panOffset: Offset = Offset.Zero,
    val showSettingsSheet: Boolean = false,
    val statusBannerMessage: String? = null,
    val filmstripThumbnails: List<Bitmap> = emptyList(),
    val autoFrameSuggestions: List<AutoFrameSuggestion> = emptyList(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false
)

class TrackerViewModel(application: Application) : AndroidViewModel(application) {

    private val decoder = VideoFrameDecoder(application)
    private val flowTracker = OpticalFlowTracker()
    private val checkpointStore = ProjectCheckpointStore(application)

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    private val _haptics = MutableSharedFlow<HapticCue>(extraBufferCapacity = 8)
    val haptics: SharedFlow<HapticCue> = _haptics.asSharedFlow()

    private var playbackJob: Job? = null
    private var trackingJob: Job? = null
    private var exportJob: Job? = null
    private var frameLoadJob: Job? = null
    private var metadataAuxJob: Job? = null
    @Volatile private var pendingScrubFrame: Int = -1

    private data class EditorSnapshot(
        val trackers: List<TrackerInstance>,
        val selectedTrackerId: String?,
        val framing: FramingSettings,
        val layers: List<AttachedLayer>,
        val inFrame: Int,
        val outFrame: Int
    )

    private val undoStack = ArrayDeque<EditorSnapshot>()
    private val redoStack = ArrayDeque<EditorSnapshot>()

    init {
        restoreLastSessionIfAvailable()
    }

    private fun restoreLastSessionIfAvailable() {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { checkpointStore.loadSession() } ?: return@launch
            val metaRes = decoder.openVideo(saved.videoUri)
            metaRes.onSuccess { meta ->
                val safeFrame = saved.currentFrame.coerceIn(0, meta.totalFrames - 1)
                val safeIn = saved.inFrame.coerceIn(0, meta.totalFrames - 1)
                val safeOut = saved.outFrame.coerceIn(safeIn, meta.totalFrames - 1)
                val bmp = decoder.getFrame(safeFrame)

                val hydratedLayers = saved.layers.map { l ->
                    if (l.type == LayerType.IMAGE && l.imageUri != null) {
                        l.copy(imageBitmap = loadScaledBitmapFromUri(l.imageUri))
                    } else l
                }

                undoStack.clear()
                redoStack.clear()
                _uiState.update {
                    it.copy(
                        metadata = meta,
                        currentFrame = safeFrame,
                        currentFrameBitmap = bmp,
                        inFrame = safeIn,
                        outFrame = safeOut,
                        trackers = saved.trackers.ifEmpty { listOf(createDefaultTracker(0, safeFrame)) },
                        selectedTrackerId = saved.selectedTrackerId ?: saved.trackers.firstOrNull()?.id,
                        layers = hydratedLayers,
                        selectedLayerId = hydratedLayers.firstOrNull()?.id,
                        framing = saved.framing,
                        settings = saved.settings,
                        canUndo = false,
                        canRedo = false,
                        statusBannerMessage = "Session restored (${saved.trackers.sumOf { t -> t.keyframes.size }} keyframes)"
                    )
                }
                refreshFilmstripAndSuggestions(bmp)
            }
        }
    }

    fun saveCheckpoint() {
        val state = _uiState.value
        val uri = state.metadata?.uri ?: return
        viewModelScope.launch(Dispatchers.IO) {
            checkpointStore.saveSession(
                videoUri = uri,
                currentFrame = state.currentFrame,
                inFrame = state.inFrame,
                outFrame = state.outFrame,
                selectedTrackerId = state.selectedTrackerId,
                trackers = state.trackers,
                layers = state.layers,
                settings = state.settings,
                framing = state.framing
            )
        }
    }

    fun loadVideoUri(uri: Uri) {
        stopPlayback()
        cancelTracking()
        runCatching {
            getApplication<Application>().contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        _uiState.update { it.copy(isLoadingClip = true, statusBannerMessage = null, exportStatus = ExportStatus.Idle) }

        viewModelScope.launch {
            val result = decoder.openVideo(uri)
            result.fold(
                onSuccess = { meta ->
                    val firstBmp = decoder.getFrame(0)
                    val initialTracker = createDefaultTracker(0, 0)
                    undoStack.clear()
                    redoStack.clear()
                    _uiState.update {
                        it.copy(
                            metadata = meta,
                            currentFrame = 0,
                            currentFrameBitmap = firstBmp,
                            inFrame = 0,
                            outFrame = (meta.totalFrames - 1).coerceAtLeast(0),
                            trackers = listOf(initialTracker),
                            selectedTrackerId = initialTracker.id,
                            layers = emptyList(),
                            selectedLayerId = null,
                            framing = FramingSettings(),
                            trackingStatus = TrackingStatus.Idle,
                            zoomScale = 1f,
                            panOffset = Offset.Zero,
                            isLoadingClip = false,
                            filmstripThumbnails = emptyList(),
                            autoFrameSuggestions = emptyList(),
                            canUndo = false,
                            canRedo = false,
                            statusBannerMessage = "Loaded ${meta.displayName} (${meta.width}x${meta.height})"
                        )
                    }
                    saveCheckpoint()
                    refreshFilmstripAndSuggestions(firstBmp)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingClip = false,
                            trackingStatus = TrackingStatus.Error(err.message ?: "Unable to open video")
                        )
                    }
                }
            )
        }
    }

    private fun refreshFilmstripAndSuggestions(seedBitmap: Bitmap?) {
        metadataAuxJob?.cancel()
        metadataAuxJob = viewModelScope.launch {
            if (seedBitmap != null && !seedBitmap.isRecycled) {
                val suggestions = withContext(Dispatchers.Default) {
                    SubjectDetector.generateAutoFrameSuggestions(seedBitmap)
                }
                _uiState.update { it.copy(autoFrameSuggestions = suggestions) }
            }
            val thumbs = decoder.extractFilmstripThumbnails(count = 8, thumbMaxDim = 112)
            _uiState.update { it.copy(filmstripThumbnails = thumbs) }
        }
    }

    fun generateAndLoadCalibrationClip() {
        stopPlayback()
        cancelTracking()
        _uiState.update { it.copy(isLoadingClip = true, statusBannerMessage = "Rendering 24fps calibration clip...") }

        viewModelScope.launch {
            val res = CalibrationClipGenerator.generateClip(getApplication())
            res.fold(
                onSuccess = { uri ->
                    loadVideoUri(uri)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingClip = false,
                            statusBannerMessage = "Calibration clip failed: ${err.message}"
                        )
                    }
                }
            )
        }
    }

    fun seekToFrame(frameIndex: Int, emitHaptic: Boolean = false) {
        val meta = _uiState.value.metadata ?: return
        val clamped = frameIndex.coerceIn(0, meta.totalFrames - 1)
        if (clamped == _uiState.value.currentFrame && _uiState.value.currentFrameBitmap != null) return

        if (emitHaptic) {
            _haptics.tryEmit(HapticCue.FRAME_STEP)
        }

        val cached = decoder.getCachedFrame(clamped)
        _uiState.update {
            it.copy(
                currentFrame = clamped,
                currentFrameBitmap = cached ?: it.currentFrameBitmap
            )
        }
        if (cached != null) {
            pendingScrubFrame = -1
            return
        }

        // Conflate rapid scrub targets so only the latest finger position decodes (zero mutex backlog)
        pendingScrubFrame = clamped
        if (frameLoadJob?.isActive == true) return

        frameLoadJob = viewModelScope.launch {
            while (true) {
                val target = pendingScrubFrame
                if (target < 0) break
                pendingScrubFrame = -1

                val bmp = decoder.getFrame(target, maxDecodeWidth = 960)
                if (bmp != null) {
                    _uiState.update { s ->
                        if (s.currentFrame == target || pendingScrubFrame < 0) {
                            s.copy(currentFrameBitmap = bmp)
                        } else s
                    }
                }
            }
        }
    }

    fun stepFrame(delta: Int) {
        stopPlayback()
        val state = _uiState.value
        val meta = state.metadata ?: return
        val next = (state.currentFrame + delta).coerceIn(0, meta.totalFrames - 1)
        seekToFrame(next, emitHaptic = true)
    }

    fun jumpToStart() {
        stopPlayback()
        seekToFrame(_uiState.value.inFrame, emitHaptic = true)
    }

    fun jumpToEnd() {
        stopPlayback()
        seekToFrame(_uiState.value.outFrame, emitHaptic = true)
    }

    fun togglePlayback() {
        if (_uiState.value.isPlaying) {
            stopPlayback()
        } else {
            startPlayback()
        }
    }

    private fun startPlayback() {
        val meta = _uiState.value.metadata ?: return
        playbackJob?.cancel()
        _uiState.update { it.copy(isPlaying = true) }

        playbackJob = viewModelScope.launch(Dispatchers.IO) {
            val frameIntervalNs = (1_000_000_000.0 / meta.fps.coerceIn(12f, 60f)).toLong().coerceAtLeast(16_000_000L)
            var seqReader = decoder.openSequentialStream(_uiState.value.currentFrame, maxDecodeWidth = 960)
            var lastStreamFrame = _uiState.value.currentFrame - 1
            try {
                while (isActive) {
                    val frameStartNs = System.nanoTime()
                    val state = _uiState.value
                    val wrapped = state.currentFrame >= state.outFrame
                    val next = if (wrapped) state.inFrame else state.currentFrame + 1

                    if (wrapped || next < lastStreamFrame) {
                        runCatching { seqReader?.close() }
                        seqReader = decoder.openSequentialStream(next, maxDecodeWidth = 960)
                    }

                    val bmp = decoder.getCachedFrame(next)
                        ?: seqReader?.nextFrame(next)?.also { decoder.cacheFrame(next, it) }
                        ?: decoder.getFrame(next, maxDecodeWidth = 960)

                    lastStreamFrame = next
                    _uiState.update {
                        it.copy(
                            currentFrame = next,
                            currentFrameBitmap = bmp ?: it.currentFrameBitmap
                        )
                    }

                    val elapsedNs = System.nanoTime() - frameStartNs
                    val remainMs = (frameIntervalNs - elapsedNs) / 1_000_000L
                    if (remainMs > 1L) {
                        delay(remainMs)
                    }
                }
            } finally {
                runCatching { seqReader?.close() }
            }
        }
    }

    fun stopPlayback() {
        playbackJob?.cancel()
        playbackJob = null
        if (_uiState.value.isPlaying) {
            _uiState.update { it.copy(isPlaying = false) }
        }
    }

    fun setInFrame(frame: Int) {
        val state = _uiState.value
        val meta = state.metadata ?: return
        val clamped = frame.coerceIn(0, (state.outFrame).coerceAtLeast(0).coerceAtMost(meta.totalFrames - 1))
        _haptics.tryEmit(HapticCue.MARKER_SET)
        _uiState.update { it.copy(inFrame = clamped) }
    }

    fun setOutFrame(frame: Int) {
        val state = _uiState.value
        val meta = state.metadata ?: return
        val clamped = frame.coerceIn(state.inFrame, meta.totalFrames - 1)
        _haptics.tryEmit(HapticCue.MARKER_SET)
        _uiState.update { it.copy(outFrame = clamped) }
    }

    fun resetTrimRange() {
        val meta = _uiState.value.metadata ?: return
        _haptics.tryEmit(HapticCue.MARKER_SET)
        _uiState.update {
            it.copy(
                inFrame = 0,
                outFrame = (meta.totalFrames - 1).coerceAtLeast(0),
                statusBannerMessage = "Trim reset to full clip"
            )
        }
    }

    fun updateZoomPan(zoom: Float, pan: Offset) {
        _uiState.update { it.copy(zoomScale = zoom, panOffset = pan) }
    }

    fun resetZoomPan() {
        _uiState.update { it.copy(zoomScale = 1f, panOffset = Offset.Zero) }
    }

    // --- Inspector Panel & Framing Controls ---

    fun selectTab(tab: InspectorTab) {
        _uiState.update { state ->
            if (!state.isInspectorExpanded) {
                state.copy(selectedTab = tab, isInspectorExpanded = true)
            } else if (state.selectedTab == tab) {
                state.copy(isInspectorExpanded = false)
            } else {
                state.copy(selectedTab = tab)
            }
        }
    }

    fun setInspectorExpanded(expanded: Boolean) {
        _uiState.update { it.copy(isInspectorExpanded = expanded) }
    }

    fun toggleInspectorExpanded() {
        _uiState.update { it.copy(isInspectorExpanded = !it.isInspectorExpanded) }
    }

    fun pushUndoSnapshot() {
        val s = _uiState.value
        if (s.metadata == null) return
        val snap = EditorSnapshot(
            trackers = s.trackers,
            selectedTrackerId = s.selectedTrackerId,
            framing = s.framing,
            layers = s.layers,
            inFrame = s.inFrame,
            outFrame = s.outFrame
        )
        if (undoStack.lastOrNull() == snap) return
        undoStack.addLast(snap)
        if (undoStack.size > 25) undoStack.removeFirst()
        redoStack.clear()
        _uiState.update { it.copy(canUndo = undoStack.isNotEmpty(), canRedo = false) }
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        val cur = _uiState.value
        val currentSnap = EditorSnapshot(
            trackers = cur.trackers,
            selectedTrackerId = cur.selectedTrackerId,
            framing = cur.framing,
            layers = cur.layers,
            inFrame = cur.inFrame,
            outFrame = cur.outFrame
        )
        val prev = undoStack.removeLast()
        redoStack.addLast(currentSnap)
        if (redoStack.size > 25) redoStack.removeFirst()
        _haptics.tryEmit(HapticCue.FRAME_STEP)
        _uiState.update {
            it.copy(
                trackers = prev.trackers,
                selectedTrackerId = prev.selectedTrackerId,
                framing = prev.framing,
                layers = prev.layers,
                inFrame = prev.inFrame,
                outFrame = prev.outFrame,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                statusBannerMessage = "Undo applied"
            )
        }
        saveCheckpoint()
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        val cur = _uiState.value
        val currentSnap = EditorSnapshot(
            trackers = cur.trackers,
            selectedTrackerId = cur.selectedTrackerId,
            framing = cur.framing,
            layers = cur.layers,
            inFrame = cur.inFrame,
            outFrame = cur.outFrame
        )
        val next = redoStack.removeLast()
        undoStack.addLast(currentSnap)
        if (undoStack.size > 25) undoStack.removeFirst()
        _haptics.tryEmit(HapticCue.FRAME_STEP)
        _uiState.update {
            it.copy(
                trackers = next.trackers,
                selectedTrackerId = next.selectedTrackerId,
                framing = next.framing,
                layers = next.layers,
                inFrame = next.inFrame,
                outFrame = next.outFrame,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                statusBannerMessage = "Redo applied"
            )
        }
        saveCheckpoint()
    }

    fun setFramingAspect(aspect: FramingAspect) {
        pushUndoSnapshot()
        _uiState.update {
            it.copy(
                framing = it.framing.copy(aspect = aspect),
                zoomScale = 1f,
                panOffset = Offset.Zero
            )
        }
        saveCheckpoint()
    }

    fun updateFraming(transform: (FramingSettings) -> FramingSettings) {
        _uiState.update { it.copy(framing = transform(it.framing)) }
    }

    fun resetFraming() {
        pushUndoSnapshot()
        _uiState.update {
            it.copy(
                framing = FramingSettings(),
                zoomScale = 1f,
                panOffset = Offset.Zero,
                statusBannerMessage = "Framing reset"
            )
        }
        saveCheckpoint()
    }

    fun scanAutoFrameSuggestions() {
        val bmp = _uiState.value.currentFrameBitmap ?: return
        viewModelScope.launch {
            val suggestions = withContext(Dispatchers.Default) {
                SubjectDetector.generateAutoFrameSuggestions(bmp)
            }
            _haptics.tryEmit(HapticCue.MARKER_SET)
            _uiState.update {
                it.copy(
                    autoFrameSuggestions = suggestions,
                    statusBannerMessage = "Found ${suggestions.size} Auto-Frame suggestions"
                )
            }
        }
    }

    fun applyAutoFrameSuggestion(suggestion: AutoFrameSuggestion) {
        val state = _uiState.value
        val frame = state.currentFrame
        pushUndoSnapshot()
        val activeId = state.selectedTrackerId ?: state.trackers.firstOrNull()?.id
        val updatedTrackers = if (activeId == null) {
            val t = createDefaultTracker(0, frame, suggestion.xNorm, suggestion.yNorm).copy(
                mode = TrackingMode.AUTO_FRAME,
                patternRadiusNorm = suggestion.radiusNorm,
                searchRadiusNorm = max(suggestion.radiusNorm * 2.5f, suggestion.radiusNorm + 0.05f)
            )
            listOf(t)
        } else {
            state.trackers.map { t ->
                if (t.id != activeId) t else {
                    val updatedKfs = PathProcessor.applyManualCorrectionAndReinterpolate(
                        keyframes = t.keyframes,
                        editedFrame = frame,
                        newX = suggestion.xNorm,
                        newY = suggestion.yNorm,
                        newPlanarCorners = null
                    )
                    PathProcessor.applySmoothing(
                        t.copy(
                            mode = TrackingMode.AUTO_FRAME,
                            patternRadiusNorm = suggestion.radiusNorm,
                            searchRadiusNorm = max(suggestion.radiusNorm * 2.5f, suggestion.radiusNorm + 0.05f),
                            keyframes = updatedKfs
                        )
                    )
                }
            }
        }
        val selId = activeId ?: updatedTrackers.firstOrNull()?.id
        _uiState.update {
            it.copy(
                trackers = updatedTrackers,
                selectedTrackerId = selId,
                framing = it.framing.copy(
                    aspect = suggestion.suggestedAspect,
                    zoom = suggestion.suggestedZoom,
                    autoFrameFollow = true,
                    autoFrameHeadroomY = suggestion.suggestedHeadroomY
                ),
                settings = it.settings.copy(previewStabilized = true),
                zoomScale = 1f,
                panOffset = Offset.Zero,
                statusBannerMessage = "${suggestion.title} applied — tap Start Tracking"
            )
        }
        _haptics.tryEmit(HapticCue.MARKER_SET)
        saveCheckpoint()
    }

    fun toggleStabilizeQuick() {
        val state = _uiState.value
        val active = state.trackers.firstOrNull { it.id == state.selectedTrackerId } ?: state.trackers.firstOrNull() ?: return
        pushUndoSnapshot()
        val nextMode = if (active.mode == TrackingMode.STABILIZE) TrackingMode.POSITION else TrackingMode.STABILIZE
        changeTrackerMode(active.id, nextMode)
        _haptics.tryEmit(HapticCue.MARKER_SET)
        saveCheckpoint()
    }

    fun autoDetectSubject() {
        val state = _uiState.value
        val bmp = state.currentFrameBitmap ?: return
        val frame = state.currentFrame
        viewModelScope.launch {
            val detected = withContext(Dispatchers.Default) {
                SubjectDetector.detectPrimarySubject(bmp)
            }
            val suggestions = withContext(Dispatchers.Default) {
                SubjectDetector.generateAutoFrameSuggestions(bmp)
            }
            pushUndoSnapshot()
            val activeId = state.selectedTrackerId ?: state.trackers.firstOrNull()?.id
            if (activeId == null) {
                val t = createDefaultTracker(0, frame, detected.xNorm, detected.yNorm).copy(
                    patternRadiusNorm = detected.suggestedRadiusNorm,
                    searchRadiusNorm = max(detected.suggestedRadiusNorm * 2.5f, detected.suggestedRadiusNorm + 0.05f)
                )
                _uiState.update {
                    it.copy(
                        trackers = listOf(t),
                        selectedTrackerId = t.id,
                        autoFrameSuggestions = suggestions,
                        statusBannerMessage = "${detected.label} — ready to track"
                    )
                }
            } else {
                updateTracker(activeId) { t ->
                    val updatedKfs = PathProcessor.applyManualCorrectionAndReinterpolate(
                        keyframes = t.keyframes,
                        editedFrame = frame,
                        newX = detected.xNorm,
                        newY = detected.yNorm,
                        newPlanarCorners = null
                    )
                    PathProcessor.applySmoothing(
                        t.copy(
                            patternRadiusNorm = detected.suggestedRadiusNorm,
                            searchRadiusNorm = max(detected.suggestedRadiusNorm * 2.5f, detected.suggestedRadiusNorm + 0.05f),
                            keyframes = updatedKfs
                        )
                    )
                }
                _uiState.update {
                    it.copy(
                        autoFrameSuggestions = suggestions,
                        statusBannerMessage = "${detected.label} — ready to track"
                    )
                }
            }
            _haptics.tryEmit(HapticCue.MARKER_SET)
            saveCheckpoint()
        }
    }

    // --- Multi-Tracker Management ---

    fun addTracker() {
        pushUndoSnapshot()
        val state = _uiState.value
        val count = state.trackers.size
        val offsetShift = ((count % 4) - 1.5f) * 0.08f
        val newT = createDefaultTracker(
            index = count,
            anchorFrame = state.currentFrame,
            initX = (0.5f + offsetShift).coerceIn(0.15f, 0.85f),
            initY = (0.5f - offsetShift * 0.6f).coerceIn(0.15f, 0.85f)
        )
        _uiState.update {
            it.copy(
                trackers = it.trackers + newT,
                selectedTrackerId = newT.id
            )
        }
    }

    fun setTrackDirection(direction: TrackDirection) {
        _uiState.update { it.copy(selectedTrackDirection = direction) }
    }

    fun selectTracker(id: String) {
        _uiState.update { it.copy(selectedTrackerId = id) }
    }

    fun recenterTracker(id: String) {
        dragTrackerCenter(id, 0.5f, 0.5f)
    }

    fun deleteTracker(id: String) {
        if (_uiState.value.trackers.size <= 1) return
        pushUndoSnapshot()
        _uiState.update { state ->
            if (state.trackers.size <= 1) return@update state
            val remaining = state.trackers.filterNot { it.id == id }
            val nextSel = if (state.selectedTrackerId == id) remaining.firstOrNull()?.id else state.selectedTrackerId
            val remainingLayers = state.layers.filterNot { it.trackerId == id }
            state.copy(
                trackers = remaining,
                selectedTrackerId = nextSel,
                layers = remainingLayers
            )
        }
        saveCheckpoint()
    }

    fun toggleTrackerEnabled(id: String) {
        updateTracker(id) { it.copy(isEnabled = !it.isEnabled) }
    }

    fun changeTrackerMode(id: String, mode: TrackingMode) {
        val frame = _uiState.value.currentFrame
        updateTracker(id) { t ->
            val currentKf = LayerRenderer.interpolateOrGetKeyframe(t, frame)
                ?: t.keyframes.values.firstOrNull()
            val cx = (currentKf?.x ?: 0.5f).coerceIn(0.15f, 0.85f)
            val cy = (currentKf?.y ?: 0.5f).coerceIn(0.15f, 0.85f)
            val updatedKfs = if (mode == TrackingMode.PLANAR) {
                val r = t.patternRadiusNorm.coerceAtLeast(0.11f)
                val defaultQuad = PlanarCorners(
                    (cx - r).coerceIn(0.03f, 0.97f), (cy - r).coerceIn(0.03f, 0.97f),
                    (cx + r).coerceIn(0.03f, 0.97f), (cy - r).coerceIn(0.03f, 0.97f),
                    (cx + r).coerceIn(0.03f, 0.97f), (cy + r).coerceIn(0.03f, 0.97f),
                    (cx - r).coerceIn(0.03f, 0.97f), (cy + r).coerceIn(0.03f, 0.97f)
                )
                val base = (currentKf ?: KeyframeData(frame, cx, cy)).copy(
                    frameIndex = frame,
                    planarCorners = currentKf?.planarCorners ?: defaultQuad,
                    smoothPlanarCorners = currentKf?.smoothPlanarCorners ?: defaultQuad
                )
                t.keyframes + (frame to base)
            } else {
                t.keyframes
            }
            PathProcessor.applySmoothing(t.copy(mode = mode, anchorFrame = frame, keyframes = updatedKfs))
        }
        if (mode == TrackingMode.AUTO_FRAME) {
            _uiState.update { it.copy(framing = it.framing.copy(autoFrameFollow = true)) }
        } else if (mode == TrackingMode.STABILIZE) {
            _uiState.update { it.copy(settings = it.settings.copy(previewStabilized = true)) }
        }
    }

    fun resizeTrackerBoxes(id: String, patternNorm: Float, searchNorm: Float) {
        updateTracker(id) {
            val pat = patternNorm.coerceIn(0.025f, 0.24f)
            val search = searchNorm.coerceIn(pat + 0.03f, 0.42f)
            it.copy(
                patternRadiusNorm = pat,
                searchRadiusNorm = search
            )
        }
    }

    fun dragTrackerCenter(id: String, normX: Float, normY: Float) {
        val frame = _uiState.value.currentFrame
        val cx = normX.coerceIn(0.02f, 0.98f)
        val cy = normY.coerceIn(0.02f, 0.98f)
        updateTracker(id) { t ->
            val existing = LayerRenderer.interpolateOrGetKeyframe(t, frame)
            val deltaX = cx - (existing?.x ?: cx)
            val deltaY = cy - (existing?.y ?: cy)
            val shiftedQuad = existing?.planarCorners?.offsetBy(deltaX, deltaY)
            val reinterpolated = PathProcessor.applyManualCorrectionAndReinterpolate(
                keyframes = t.keyframes,
                editedFrame = frame,
                newX = cx,
                newY = cy,
                newPlanarCorners = shiftedQuad
            )
            PathProcessor.applySmoothing(t.copy(keyframes = reinterpolated))
        }
    }

    fun dragPlanarCorner(id: String, cornerIndex: Int, normX: Float, normY: Float) {
        val frame = _uiState.value.currentFrame
        val nx = normX.coerceIn(0.01f, 0.99f)
        val ny = normY.coerceIn(0.01f, 0.99f)
        updateTracker(id) { t ->
            val existing = LayerRenderer.interpolateOrGetKeyframe(t, frame)
            val cx = existing?.x ?: 0.5f
            val cy = existing?.y ?: 0.5f
            val r = t.patternRadiusNorm.coerceAtLeast(0.11f)
            val baseQuad = existing?.planarCorners ?: PlanarCorners(
                cx - r, cy - r, cx + r, cy - r, cx + r, cy + r, cx - r, cy + r
            )
            val updatedQuad = when (cornerIndex) {
                0 -> baseQuad.copy(topLeftX = nx, topLeftY = ny)
                1 -> baseQuad.copy(topRightX = nx, topRightY = ny)
                2 -> baseQuad.copy(bottomRightX = nx, bottomRightY = ny)
                else -> baseQuad.copy(bottomLeftX = nx, bottomLeftY = ny)
            }
            val (ncx, ncy) = updatedQuad.center()
            val reinterpolated = PathProcessor.applyManualCorrectionAndReinterpolate(
                keyframes = t.keyframes,
                editedFrame = frame,
                newX = ncx,
                newY = ncy,
                newPlanarCorners = updatedQuad
            )
            PathProcessor.applySmoothing(t.copy(keyframes = reinterpolated))
        }
    }

    fun clearTrackerPath(id: String) {
        pushUndoSnapshot()
        val frame = _uiState.value.currentFrame
        updateTracker(id) { t ->
            val cur = t.keyframes[frame] ?: KeyframeData(frame, 0.5f, 0.5f, isManualKeyframe = true)
            val single = cur.copy(
                frameIndex = frame,
                isManualKeyframe = true,
                isLowConfidence = false,
                confidence = 1f
            )
            PathProcessor.applySmoothing(t.copy(anchorFrame = frame, keyframes = mapOf(frame to single)))
        }
        _uiState.update { it.copy(trackingStatus = TrackingStatus.Idle) }
        saveCheckpoint()
    }

    fun jumpToNextRedFrame(id: String) {
        val tracker = _uiState.value.trackers.firstOrNull { it.id == id } ?: return
        val cur = _uiState.value.currentFrame
        val reds = tracker.keyframes.values.filter { it.isLowConfidence }.map { it.frameIndex }.sorted()
        if (reds.isEmpty()) return
        val next = reds.firstOrNull { it > cur } ?: reds.first()
        seekToFrame(next, emitHaptic = true)
    }

    // --- Tracking Engine Execution ---

    fun startTracking(direction: TrackDirection, overrideStartFrame: Int? = null) {
        stopPlayback()
        trackingJob?.cancel()

        val state = _uiState.value
        state.metadata ?: return
        val activeTracker = state.trackers.firstOrNull { it.id == state.selectedTrackerId }
            ?: state.trackers.firstOrNull()
            ?: return

        val startFrame = (overrideStartFrame ?: state.currentFrame).coerceIn(state.inFrame, state.outFrame)
        val settings = state.settings
        pushUndoSnapshot()

        trackingJob = viewModelScope.launch(Dispatchers.Default) {
            var workingTracker = activeTracker
            var lastUiEmitNs = 0L
            try {
                if (!workingTracker.keyframes.containsKey(startFrame)) {
                    val nearest = workingTracker.keyframes.values.minByOrNull { abs(it.frameIndex - startFrame) }
                    val anchorKf = KeyframeData(
                        frameIndex = startFrame,
                        x = nearest?.x ?: 0.5f,
                        y = nearest?.y ?: 0.5f,
                        scale = nearest?.scale ?: 1f,
                        rotationDeg = nearest?.rotationDeg ?: 0f,
                        confidence = 1f,
                        isManualKeyframe = true,
                        planarCorners = nearest?.planarCorners
                    )
                    workingTracker = workingTracker.copy(
                        anchorFrame = startFrame,
                        keyframes = workingTracker.keyframes + (startFrame to anchorKf)
                    )
                    updateTrackerImmediate(workingTracker)
                }

                val stepsQueue = buildTrackingPlan(startFrame, state.inFrame, state.outFrame, direction)
                if (stepsQueue.isEmpty()) {
                    _uiState.update { it.copy(trackingStatus = TrackingStatus.Completed(workingTracker.keyframes.size, 1f)) }
                    return@launch
                }

                val totalSteps = stepsQueue.size
                var processed = 0
                val startNano = System.nanoTime()
                var confidenceSum = 0f

                val segments = when (direction) {
                    TrackDirection.FORWARD -> listOf((startFrame until state.outFrame).map { it to it + 1 })
                    TrackDirection.BACKWARD -> listOf((startFrame downTo state.inFrame + 1).map { it to it - 1 })
                    TrackDirection.BIDIRECTIONAL -> listOf(
                        (startFrame until state.outFrame).map { it to it + 1 },
                        (startFrame downTo state.inFrame + 1).map { it to it - 1 }
                    )
                }

                for (segment in segments) {
                    if (segment.isEmpty()) continue

                    val segStart = segment.first().first
                    val isForward = segment.first().second > segStart
                    val seqReader = if (isForward) decoder.openSequentialStream(segStart, maxDecodeWidth = 1440) else null

                    try {
                        var prevBmp = seqReader?.nextFrame(segStart)
                            ?: decoder.getFrame(segStart, maxDecodeWidth = 1440)
                            ?: throw IllegalStateException("Could not decode frame $segStart")
                        var prevPyr = flowTracker.buildDownscaledPyramid(prevBmp, settings.downscaleWidth)
                        var prevKf = workingTracker.keyframes.getValue(segStart)

                        var template = if (workingTracker.mode != TrackingMode.PLANAR) {
                            flowTracker.extractFullResPattern(prevBmp, prevKf.x, prevKf.y, workingTracker.patternRadiusNorm)
                        } else null
                        var cornerTemplates = if (workingTracker.mode == TrackingMode.PLANAR && prevKf.planarCorners != null) {
                            extractPlanarTemplates(prevBmp, prevKf.planarCorners!!, workingTracker.patternRadiusNorm * 0.7f)
                        } else null

                        var framesSinceTemplateUpdate = 0

                        for ((_, nextFrame) in segment) {
                            ensureActive()

                            val currBmp = seqReader?.nextFrame(nextFrame)
                                ?: decoder.getFrame(nextFrame, maxDecodeWidth = 1440)
                                ?: throw IllegalStateException("Could not decode frame $nextFrame")
                            val currPyr = flowTracker.buildDownscaledPyramid(currBmp, settings.downscaleWidth)

                            val stepRes = flowTracker.trackFrame(
                                prevPyramid = prevPyr,
                                currPyramid = currPyr,
                                currFullBitmap = currBmp,
                                prevKeyframe = prevKf,
                                mode = workingTracker.mode,
                                patternRadiusNorm = workingTracker.patternRadiusNorm,
                                searchRadiusNorm = workingTracker.searchRadiusNorm,
                                template = template,
                                cornerTemplates = cornerTemplates
                            )

                            val rawNewKf = stepRes.keyframe.copy(
                                frameIndex = nextFrame,
                                isLowConfidence = stepRes.keyframe.confidence < settings.confidenceThreshold || stepRes.outOfFrame
                            )
                            val updatedRawMap = workingTracker.keyframes + (nextFrame to rawNewKf)

                            processed++
                            confidenceSum += rawNewKf.confidence
                            val elapsedSec = ((System.nanoTime() - startNano) / 1_000_000_000.0).coerceAtLeast(0.05)
                            val trackFps = (processed / elapsedSec).toFloat()

                            if (rawNewKf.isLowConfidence) {
                                workingTracker = PathProcessor.applySmoothing(workingTracker.copy(keyframes = updatedRawMap))
                                _haptics.tryEmit(HapticCue.LOW_CONFIDENCE)
                                _uiState.update { s ->
                                    s.copy(
                                        currentFrame = nextFrame,
                                        currentFrameBitmap = currBmp,
                                        trackers = s.trackers.map { if (it.id == workingTracker.id) workingTracker else it },
                                        trackingStatus = TrackingStatus.PausedLowConfidence(
                                            frameIndex = nextFrame,
                                            confidence = rawNewKf.confidence,
                                            trackerId = workingTracker.id,
                                            direction = direction,
                                            reason = if (stepRes.outOfFrame) {
                                                "Target left frame boundary at F ${nextFrame + 1}"
                                            } else {
                                                "Confidence dropped to ${(rawNewKf.confidence * 100).toInt()}% at F ${nextFrame + 1}"
                                            }
                                        )
                                    )
                                }
                                saveCheckpoint()
                                return@launch
                            }

                            // Run full-path smoothing periodically during tracking (keeps tracking O(N), not O(N^2))
                            workingTracker = if (processed % 6 == 0) {
                                PathProcessor.applySmoothing(workingTracker.copy(keyframes = updatedRawMap))
                            } else {
                                workingTracker.copy(keyframes = updatedRawMap)
                            }

                            framesSinceTemplateUpdate++
                            if (settings.autoUpdateIntervalFrames > 0 &&
                                framesSinceTemplateUpdate >= settings.autoUpdateIntervalFrames &&
                                rawNewKf.confidence >= max(0.78f, settings.confidenceThreshold + 0.12f)
                            ) {
                                if (workingTracker.mode == TrackingMode.PLANAR && rawNewKf.planarCorners != null) {
                                    cornerTemplates = extractPlanarTemplates(currBmp, rawNewKf.planarCorners, workingTracker.patternRadiusNorm * 0.7f)
                                } else {
                                    template = flowTracker.extractFullResPattern(currBmp, rawNewKf.x, rawNewKf.y, workingTracker.patternRadiusNorm)
                                }
                                framesSinceTemplateUpdate = 0
                            }

                            // Throttle live UI frame updates to ~30fps max so CV engine isn't bottlenecked by Compose redraws
                            val nowNs = System.nanoTime()
                            if (nowNs - lastUiEmitNs >= 32_000_000L || processed == totalSteps) {
                                lastUiEmitNs = nowNs
                                _uiState.update { s ->
                                    s.copy(
                                        currentFrame = nextFrame,
                                        currentFrameBitmap = currBmp,
                                        trackers = s.trackers.map { if (it.id == workingTracker.id) workingTracker else it },
                                        trackingStatus = TrackingStatus.Running(
                                            TrackingProgress(
                                                currentFrame = nextFrame,
                                                processedCount = processed,
                                                totalToProcess = totalSteps,
                                                fps = trackFps,
                                                direction = direction,
                                                activeTrackerName = workingTracker.name
                                            )
                                        )
                                    )
                                }
                            }

                            if (processed % 20 == 0) {
                                saveCheckpoint()
                            }

                            if (settings.thermalThrottleEnabled && processed % 8 == 0) {
                                val cooldownMs = computeThermalCooldownMs()
                                if (cooldownMs > 0L) delay(cooldownMs)
                            }

                            prevBmp = currBmp
                            prevPyr = currPyr
                            prevKf = rawNewKf
                        }
                    } finally {
                        runCatching { seqReader?.close() }
                    }
                }

                // Final full-path smoothing pass upon completion
                workingTracker = PathProcessor.applySmoothing(workingTracker)
                _haptics.tryEmit(HapticCue.TRACKING_DONE)
                val avgConf = if (processed > 0) confidenceSum / processed else 1f
                _uiState.update { s ->
                    s.copy(
                        trackers = s.trackers.map { if (it.id == workingTracker.id) workingTracker else it },
                        trackingStatus = TrackingStatus.Completed(processed, avgConf),
                        statusBannerMessage = String.format("Tracked %d frames · Avg Conf %.0f%%", processed, avgConf * 100f)
                    )
                }
                saveCheckpoint()
            } catch (_: kotlinx.coroutines.CancellationException) {
                workingTracker = PathProcessor.applySmoothing(workingTracker)
                _uiState.update { s ->
                    s.copy(
                        trackers = s.trackers.map { if (it.id == workingTracker.id) workingTracker else it },
                        trackingStatus = TrackingStatus.Idle
                    )
                }
                saveCheckpoint()
            } catch (err: Throwable) {
                _uiState.update {
                    it.copy(trackingStatus = TrackingStatus.Error(err.message ?: "Tracking failed"))
                }
            }
        }
    }

    fun resumeAfterLowConfidence() {
        val status = _uiState.value.trackingStatus as? TrackingStatus.PausedLowConfidence ?: return
        val frame = _uiState.value.currentFrame
        updateTracker(status.trackerId) { t ->
            val kf = t.keyframes[frame]
            if (kf != null) {
                PathProcessor.applySmoothing(
                    t.copy(
                        keyframes = t.keyframes + (frame to kf.copy(
                            isManualKeyframe = true,
                            isLowConfidence = false,
                            confidence = 1f
                        ))
                    )
                )
            } else t
        }
        startTracking(status.direction, overrideStartFrame = frame)
    }

    fun dismissTrackingBanner() {
        _uiState.update { it.copy(trackingStatus = TrackingStatus.Idle, statusBannerMessage = null) }
    }

    fun showBanner(message: String) {
        _uiState.update { it.copy(statusBannerMessage = message) }
    }

    fun cancelTracking() {
        trackingJob?.cancel()
        trackingJob = null
        _uiState.update { it.copy(trackingStatus = TrackingStatus.Idle) }
    }

    private fun extractPlanarTemplates(
        bmp: Bitmap,
        corners: PlanarCorners,
        radiusNorm: Float
    ): List<OpticalFlowTracker.PatternTemplate?> {
        return listOf(
            flowTracker.extractFullResPattern(bmp, corners.topLeftX, corners.topLeftY, radiusNorm, 29),
            flowTracker.extractFullResPattern(bmp, corners.topRightX, corners.topRightY, radiusNorm, 29),
            flowTracker.extractFullResPattern(bmp, corners.bottomRightX, corners.bottomRightY, radiusNorm, 29),
            flowTracker.extractFullResPattern(bmp, corners.bottomLeftX, corners.bottomLeftY, radiusNorm, 29)
        )
    }

    private fun buildTrackingPlan(start: Int, inF: Int, outF: Int, dir: TrackDirection): List<Int> {
        return when (dir) {
            TrackDirection.FORWARD -> ((start + 1)..outF).toList()
            TrackDirection.BACKWARD -> ((start - 1) downTo inF).toList()
            TrackDirection.BIDIRECTIONAL -> ((start + 1)..outF).toList() + ((start - 1) downTo inF).toList()
        }
    }

    private fun computeThermalCooldownMs(): Long {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0L
        val pm = getApplication<Application>().getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return 0L
        return when (pm.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_MODERATE -> 20L
            PowerManager.THERMAL_STATUS_SEVERE -> 65L
            PowerManager.THERMAL_STATUS_CRITICAL,
            PowerManager.THERMAL_STATUS_EMERGENCY -> 140L
            else -> 0L
        }
    }

    // --- Layer Management ---

    fun addLayer(type: LayerType) {
        val state = _uiState.value
        val trackerId = state.selectedTrackerId ?: state.trackers.firstOrNull()?.id ?: return
        pushUndoSnapshot()
        val count = state.layers.count { it.type == type } + 1
        val newLayer = AttachedLayer(
            name = "${type.label.uppercase()} $count",
            type = type,
            trackerId = trackerId,
            offsetY = if (type == LayerType.TEXT) -0.10f else 0f
        )
        _uiState.update {
            it.copy(
                layers = it.layers + newLayer,
                selectedLayerId = newLayer.id
            )
        }
        saveCheckpoint()
    }

    fun selectLayer(layerId: String) {
        _uiState.update { it.copy(selectedLayerId = layerId) }
    }

    fun updateLayer(updated: AttachedLayer) {
        _uiState.update { state ->
            state.copy(layers = state.layers.map { if (it.id == updated.id) updated else it })
        }
    }

    fun attachImageToLayer(layerId: String, uri: Uri) {
        viewModelScope.launch {
            val bmp = withContext(Dispatchers.IO) { loadScaledBitmapFromUri(uri) }
            if (bmp != null) {
                pushUndoSnapshot()
                _uiState.update { state ->
                    state.copy(
                        layers = state.layers.map {
                            if (it.id == layerId) it.copy(imageUri = uri, imageBitmap = bmp) else it
                        }
                    )
                }
                saveCheckpoint()
            }
        }
    }

    fun deleteLayer(layerId: String) {
        pushUndoSnapshot()
        _uiState.update { state ->
            val rem = state.layers.filterNot { it.id == layerId }
            val nextSel = if (state.selectedLayerId == layerId) rem.firstOrNull()?.id else state.selectedLayerId
            state.copy(layers = rem, selectedLayerId = nextSel)
        }
        saveCheckpoint()
    }

    private fun loadScaledBitmapFromUri(uri: Uri): Bitmap? {
        return runCatching {
            val resolver = getApplication<Application>().contentResolver
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            val maxDim = max(opts.outWidth, opts.outHeight)
            var sample = 1
            while (maxDim / sample > 900) sample *= 2
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
        }.getOrNull()
    }

    // --- Smoothing & Settings ---

    fun changeSmoothing(trackerId: String, method: SmoothingMethod, strength: Float) {
        updateTracker(trackerId) { t ->
            PathProcessor.applySmoothing(t.copy(smoothingMethod = method, smoothingStrength = strength.coerceIn(0f, 1f)))
        }
    }

    fun togglePreviewStabilized(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(previewStabilized = enabled)) }
    }

    fun setShowSettingsSheet(show: Boolean) {
        _uiState.update { it.copy(showSettingsSheet = show) }
    }

    fun updateSettings(newSettings: EngineSettings) {
        _uiState.update { it.copy(settings = newSettings) }
        saveCheckpoint()
    }

    // --- Export & Prompt/Config Utility ---

    fun buildShareableConfigText(): String {
        val state = _uiState.value
        return DataExporter.buildShareableConfigText(
            metadata = state.metadata,
            trackers = state.trackers,
            layers = state.layers,
            framing = state.framing,
            settings = state.settings,
            inFrame = state.inFrame,
            outFrame = state.outFrame
        )
    }

    fun exportRenderedVideo() {
        val state = _uiState.value
        val meta = state.metadata ?: return
        stopPlayback()
        cancelTracking()
        exportJob?.cancel()

        exportJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    exportStatus = ExportStatus.Running(
                        com.example.models.ExportProgress(0, (state.outFrame - state.inFrame + 1).coerceAtLeast(1), 0f, "Initializing encoder...")
                    )
                )
            }
            val result = VideoExporter.exportVideo(
                context = getApplication(),
                decoder = decoder,
                metadata = meta,
                inFrame = state.inFrame,
                outFrame = state.outFrame,
                trackers = state.trackers,
                layers = state.layers,
                framing = state.framing,
                applyStabilization = state.settings.previewStabilized,
                onProgress = { prog ->
                    _uiState.update { it.copy(exportStatus = ExportStatus.Running(prog)) }
                }
            )
            result.fold(
                onSuccess = { res ->
                    _haptics.tryEmit(HapticCue.TRACKING_DONE)
                    _uiState.update {
                        it.copy(
                            exportStatus = ExportStatus.Completed(
                                message = "Saved to ${res.displayLocation}",
                                outputUri = res.uri,
                                mimeType = "video/mp4"
                            )
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(exportStatus = ExportStatus.Error("Export failed: ${err.message}"))
                    }
                }
            )
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
        exportJob = null
        _uiState.update { it.copy(exportStatus = ExportStatus.Idle) }
    }

    fun exportTrackingJson() {
        val state = _uiState.value
        val meta = state.metadata ?: return
        viewModelScope.launch {
            val res = DataExporter.exportJson(getApplication(), meta, state.trackers)
            res.fold(
                onSuccess = { r ->
                    _haptics.tryEmit(HapticCue.TRACKING_DONE)
                    _uiState.update {
                        it.copy(exportStatus = ExportStatus.Completed("Saved ${r.displayLocation}", r.uri, r.mimeType))
                    }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(exportStatus = ExportStatus.Error("JSON export failed: ${err.message}")) }
                }
            )
        }
    }

    fun exportTrackingCsv() {
        val state = _uiState.value
        val meta = state.metadata ?: return
        viewModelScope.launch {
            val res = DataExporter.exportCsv(getApplication(), meta, state.trackers)
            res.fold(
                onSuccess = { r ->
                    _haptics.tryEmit(HapticCue.TRACKING_DONE)
                    _uiState.update {
                        it.copy(exportStatus = ExportStatus.Completed("Saved ${r.displayLocation}", r.uri, r.mimeType))
                    }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(exportStatus = ExportStatus.Error("CSV export failed: ${err.message}")) }
                }
            )
        }
    }

    private fun updateTracker(id: String, transform: (TrackerInstance) -> TrackerInstance) {
        _uiState.update { state ->
            state.copy(trackers = state.trackers.map { if (it.id == id) transform(it) else it })
        }
    }

    private fun updateTrackerImmediate(updated: TrackerInstance) {
        _uiState.update { state ->
            state.copy(trackers = state.trackers.map { if (it.id == updated.id) updated else it })
        }
    }

    private fun createDefaultTracker(
        index: Int,
        anchorFrame: Int,
        initX: Float = 0.5f,
        initY: Float = 0.5f
    ): TrackerInstance {
        val color = nextTrackerColor(index)
        return TrackerInstance(
            name = "TRK-${index + 1}",
            color = color,
            anchorFrame = anchorFrame,
            keyframes = mapOf(
                anchorFrame to KeyframeData(
                    frameIndex = anchorFrame,
                    x = initX,
                    y = initY,
                    confidence = 1f,
                    isManualKeyframe = true
                )
            )
        )
    }

    override fun onCleared() {
        saveCheckpoint()
        playbackJob?.cancel()
        trackingJob?.cancel()
        exportJob?.cancel()
        decoder.release()
        super.onCleared()
    }
}
