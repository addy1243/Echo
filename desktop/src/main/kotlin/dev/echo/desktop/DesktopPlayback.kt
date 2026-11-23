package dev.echo.desktop

import dev.echo.core.Track
import dev.echo.core.connected.EngineCapture
import dev.echo.core.connected.EngineFence
import dev.echo.core.connected.EngineObservation
import dev.echo.core.connected.GroupRef
import dev.echo.core.connected.CONNECTED_V2_CAPABILITY_GROUP
import dev.echo.core.connected.CONNECTED_V2_CAPABILITY_GROUP_QUEUE
import dev.echo.core.connected.CONNECTED_V2_CAPABILITY_MOVE
import dev.echo.core.connected.CONNECTED_V2_CAPABILITY_QUEUE
import dev.echo.core.connected.CONNECTED_V2_CAPABILITY_SYNC
import dev.echo.core.connected.NativePlaybackBridgeV2
import dev.echo.core.connected.PortableRecording
import dev.echo.core.connected.QueueOccurrence
import dev.echo.core.connected.RepeatModeV2
import dev.echo.core.connected.TransferQueue
import dev.echo.core.connected.validateEngineCapture
import dev.echo.core.connected.validateEngineFence
import dev.echo.core.connected.validateTransferQueue
import dev.echo.data.firebase.ConnectedPlaybackAction
import dev.echo.data.firebase.ConnectedPlaybackCommand
import dev.echo.data.provider.YouTubeProvider
import java.io.Closeable
import java.io.File
import java.util.concurrent.Executors
import java.util.UUID
import kotlin.time.TimeSource
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.collectLatest
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter

enum class DesktopRepeatMode { OFF, ALL, ONE }

internal fun desktopPlaybackRetryDelayMs(attempt: Int): Long = when (attempt) {
    1 -> 1_000L
    2 -> 3_000L
    else -> minOf(60_000L, 6_000L * (1L shl (attempt - 3).coerceIn(0, 10)))
}

internal const val DESKTOP_PLAYBACK_MAX_RETRIES = 5
internal fun shouldRetryDesktopPlayback(bounded: Boolean, nextAttempt: Int, responseCode: Int?): Boolean =
    responseCode?.let { it in 400..499 } != true && (!bounded || nextAttempt in 1..DESKTOP_PLAYBACK_MAX_RETRIES)

internal fun desktopPlaybackIsActive(state: DesktopPlaybackState): Boolean = state.playing || state.retrying
internal fun desktopPlaybackHasPlayIntent(state: DesktopPlaybackState, wantsPlaying: Boolean): Boolean =
    wantsPlaying || state.playing || state.retrying
internal fun desktopPlaybackNeedsReload(state: DesktopPlaybackState, playerAvailable: Boolean): Boolean =
    state.current != null && !state.loading && !state.playing && !playerAvailable && state.error == null &&
        !(state.positionMs >= state.durationMs && state.durationMs > 0)

internal fun pausedForStageTransition(state: DesktopPlaybackState): DesktopPlaybackState = state.copy(
    playing = false, loading = false, retrying = false, transportRevision = state.transportRevision + 1,
)

internal fun finishDesktopPlaybackRetry(state: DesktopPlaybackState, trackId: String, occurrence: Long) =
    if (state.retrying && state.current?.id == trackId && state.occurrence == occurrence) state.copy(retrying = false) else state

internal fun desktopPlaybackRetryIsCurrent(attempt: Long, currentAttempt: Long) = attempt == currentAttempt

data class DesktopPlaybackState(
    val queue: List<Track> = emptyList(),
    val index: Int = -1,
    val playing: Boolean = false,
    val loading: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val volume: Float = 0.7f,
    val error: String? = null,
    val occurrence: Long = 0,
    val queueRevision: Long = 0,
    val transportRevision: Long = 0,
    val repeatMode: DesktopRepeatMode = DesktopRepeatMode.OFF,
    val ended: Boolean = false,
    val sleepRemainingMs: Long? = null,
    val displacedMoveOperationId: String? = null,
    val retrying: Boolean = false,
) {
    val current: Track? get() = queue.getOrNull(index)
    val canRetainCurrent: Boolean get() = current != null && !ended && !loading && error == null
}

internal fun upcomingDesktopTracks(state: DesktopPlaybackState): List<Track> =
    if (state.current == null) emptyList() else state.queue.drop(state.index + 1) +
        if (state.repeatMode == DesktopRepeatMode.ALL) state.queue.take(state.index) else emptyList()

internal fun stagePreparationWindow(state: DesktopPlaybackState): List<Track> {
    val current = state.current ?: return emptyList()
    fun step(index: Int, direction: Int): Int? = when {
        state.repeatMode == DesktopRepeatMode.ALL && state.queue.isNotEmpty() ->
            (index + direction + state.queue.size) % state.queue.size
        index + direction in state.queue.indices -> index + direction
        else -> null
    }
    val behind = buildList {
        var previous = state.index
        repeat(2) {
            previous = step(previous, -1) ?: return@repeat
            add(state.queue[previous])
        }
    }
    val ahead = buildList {
        var next = state.index
        repeat(2) {
            next = step(next, 1) ?: return@repeat
            add(state.queue[next])
        }
    }
    return behind + current + ahead
}

internal fun stagePreparationPriority(state: DesktopPlaybackState): List<Track> {
    val window = stagePreparationWindow(state)
    if (window.isEmpty()) return emptyList()
    val behindCount = if (state.repeatMode == DesktopRepeatMode.ALL) 2 else minOf(2, state.index)
    val ahead = window.drop(behindCount + 1)
    return ahead + window.drop(behindCount).take(1) + window.take(behindCount)
}

internal data class StagePreparationFence(
    val queueRevision: Long, val occurrence: Long, val transportRevision: Long, val index: Int,
    val queueIds: List<String>, val repeatMode: DesktopRepeatMode,
    val targetEnabled: Boolean = true, val wantsPlaying: Boolean = true, val offlineOnly: Boolean = false,
)

internal fun stagePreparationFence(state: DesktopPlaybackState, targetEnabled: Boolean = true,
    wantsPlaying: Boolean = true, offlineOnly: Boolean = false) = StagePreparationFence(
    state.queueRevision, state.occurrence, state.transportRevision, state.index, state.queue.map { it.id }, state.repeatMode,
    targetEnabled, wantsPlaying, offlineOnly,
)

internal fun stagePreparationFenceIsCurrent(captured: StagePreparationFence, current: DesktopPlaybackState,
    targetEnabled: Boolean = true, wantsPlaying: Boolean = true, offlineOnly: Boolean = false) =
    captured == stagePreparationFence(current, targetEnabled, wantsPlaying, offlineOnly)

internal data class StagePreparationFlowKey(
    val fence: StagePreparationFence,
    val version: Long,
    val playing: Boolean,
    val loading: Boolean,
    val retrying: Boolean,
    val ended: Boolean,
    val connectedGroup: Boolean,
)

internal fun stagePreparationFlowKey(state: DesktopPlaybackState, version: Long, targetEnabled: Boolean,
    wantsPlaying: Boolean, offlineOnly: Boolean, connectedGroup: Boolean) = StagePreparationFlowKey(
    stagePreparationFence(state, targetEnabled, wantsPlaying, offlineOnly), version,
    state.playing, state.loading, state.retrying, state.ended, connectedGroup,
)

internal fun shouldPrepareStageMedia(state: DesktopPlaybackState, targetEnabled: Boolean,
    wantsPlaying: Boolean, offlineOnly: Boolean, connectedGroup: Boolean) =
    targetEnabled && wantsPlaying && state.playing && !state.loading && !state.ended && state.current != null &&
        !offlineOnly && !connectedGroup

internal fun appendedDesktopQueue(state: DesktopPlaybackState, items: List<Track>, next: Boolean): DesktopPlaybackState? {
    val current = state.current ?: return null
    val upcoming = upcomingDesktopTracks(state)
    val combined = listOf(current) + if (next) items + upcoming else upcoming + items
    if (combined.size > 10_000) return null
    return state.copy(queue = combined, index = 0, queueRevision = state.queueRevision + 1)
}

internal fun retainedDesktopQueue(state: DesktopPlaybackState, items: List<Track>, expectedOccurrence: Long,
    anchorId: String?, expectedQueueRevision: Long?): DesktopPlaybackState? {
    if (state.occurrence != expectedOccurrence || expectedQueueRevision != null && state.queueRevision != expectedQueueRevision ||
        items.isEmpty() || items.size > 10_000 || items.any { it.sourceUri == null || it.provider !in setOf("local", "youtube") }) return null
    if (anchorId == null) return state.copy(queue = items.toList(), index = 0, queueRevision = state.queueRevision + 1)
    if (!state.canRetainCurrent || anchorId != state.current?.id || items.first().id != anchorId) return null
    return state.copy(queue = listOf(state.current!!) + items.drop(1), index = 0, queueRevision = state.queueRevision + 1)
}

internal fun editDesktopUpcoming(state: DesktopPlaybackState, from: Int, to: Int?, expectedOccurrence: Long,
    expectedQueueRevision: Long): DesktopPlaybackState? {
    val upcoming = (state.index + 1 until state.queue.size).toList() +
        if (state.repeatMode == DesktopRepeatMode.ALL) (0 until state.index).toList() else emptyList()
    if (state.current == null || state.occurrence != expectedOccurrence || state.queueRevision != expectedQueueRevision ||
        from !in upcoming || to != null && to !in upcoming) return null
    val order = if (state.repeatMode == DesktopRepeatMode.ALL) listOf(state.index) + upcoming else state.queue.indices.toList()
    val items = order.map { state.queue[it] }.toMutableList()
    val moved = items.removeAt(order.indexOf(from))
    if (to != null) items.add(order.indexOf(to), moved)
    return state.copy(queue = items, index = order.indexOf(state.index), queueRevision = state.queueRevision + 1)
}

internal fun portableDesktopRecording(track: Track): PortableRecording {
    require(track.provider == "youtube" && track.id.matches(Regex("youtube:[A-Za-z0-9_-]{11}"))) {
        "${track.title.ifBlank { "This song" }} is not available on the other device. Only public YouTube recordings can move between Echo players."
    }
    return PortableRecording(track.id, track.title, track.artist, track.durationMs)
}

internal fun transferQueueForDesktop(state: DesktopPlaybackState, stableEntries: List<QueueOccurrence>? = null): TransferQueue {
    val current = state.current ?: error("There is no current song to move")
    val traversal = listOf(current) + upcomingDesktopTracks(state)
    require(traversal.size <= 500) { "The queue has more than 500 entries and cannot be moved" }
    val entries = if (stableEntries != null && stableEntries.map { it.recording.id } == traversal.map { it.id }) stableEntries
    else traversal.mapIndexed { index, track ->
        val recording = try { portableDesktopRecording(track) }
        catch (error: IllegalArgumentException) { throw IllegalArgumentException("Queue position ${index + 1} (${track.title.ifBlank { "Unknown song" }}): ${error.message}") }
        QueueOccurrence(UUID.randomUUID().toString(), recording)
    }
    return TransferQueue(entries, when (state.repeatMode) {
        DesktopRepeatMode.OFF -> RepeatModeV2.OFF
        DesktopRepeatMode.ONE -> RepeatModeV2.ONE
        DesktopRepeatMode.ALL -> RepeatModeV2.ALL
    }, shuffleEnabled = false)
}

private fun portableTrack(recording: PortableRecording) = Track(
    id = recording.id, title = recording.title, artist = recording.artist, durationMs = recording.durationMs,
    provider = "youtube", sourceUri = "https://www.youtube.com/watch?v=${recording.id.removePrefix("youtube:")}",
)

internal fun safeEngineRecordingId(track: Track): String = if (track.provider == "youtube" &&
    track.id.matches(Regex("youtube:[A-Za-z0-9_-]{11}"))) track.id else "local:" +
    java.security.MessageDigest.getInstance("SHA-256").digest(track.id.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

class DesktopPlayback(
    private val provider: YouTubeProvider = YouTubeProvider(),
    private val offline: DesktopOfflineRepository? = null,
    recoveryFile: File = File(System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"), "EchoMusic/playback-v2-recovery.json"),
    findLocalTrack: (String) -> Track? = { null },
    private val boundTransientPlaybackRetries: Boolean = false,
    private val stageMediaCache: DesktopStageMediaCache? = null,
    private val onHistory: (Track, String, Long) -> Unit = { _, _, _ -> },
) : Closeable, NativePlaybackBridgeV2 {
    fun isV2Participating(): Boolean = activeGroup != null || preparedTransfer != null ||
        preparingTransferOperationId != null || activatingTransferOperationId != null
    fun isInConnectedGroup(): Boolean = activeGroup != null

    /** Restore the saved independent queue paused when presence is stopped or the account changes. */
    suspend fun leaveConnectedGroupPaused() {
        val ref = activeGroup ?: run {
            withContext(dispatcher) { preparedTransfer?.let(::discardPrepared) }
            return
        }
        leaveGroupPaused(ref.groupId, ref.epoch)
    }
    private val dispatcher = Executors.newSingleThreadExecutor { task -> Thread(task, "Echo audio").apply { isDaemon = true } }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val mutableState = MutableStateFlow(DesktopPlaybackState())
    val state: StateFlow<DesktopPlaybackState> = mutableState
    private var factory: MediaPlayerFactory? = null
    private var player: MediaPlayer? = null
    private var source: DesktopAudioSource? = null
    private var cachedLease: CachedStageFile? = null
    private data class NativeSlot(val player: MediaPlayer?, val source: DesktopAudioSource?, val state: DesktopPlaybackState,
        val cachedLease: CachedStageFile? = null)
    private data class PreparedTransfer(
        val operationId: String,
        val queue: TransferQueue,
        val tracks: List<Track>,
        val player: MediaPlayer,
        val source: DesktopAudioSource,
        val expectedTarget: EngineFence,
        val group: GroupRef?,
    )
    private val bridgeSessionId = UUID.randomUUID().toString()
    @Volatile private var preparedTransfer: PreparedTransfer? = null
    @Volatile private var preparingTransferOperationId: String? = null
    @Volatile private var activatingTransferOperationId: String? = null
    private val displacedTransfers = mutableMapOf<String, NativeSlot>()
    private val groupBackups = mutableMapOf<String, NativeSlot>()
    private val recovery = DesktopPlaybackRecovery(recoveryFile, findLocalTrack)
    @Volatile private var activeGroup: GroupRef? = null
    private var activeTransferQueue: TransferQueue? = null
    private var cachedCaptureKey: Pair<Long, Long>? = null
    private var cachedCaptureQueue: TransferQueue? = null
    override val sessionId: String get() = bridgeSessionId
    private var load: Job? = null
    private var retryJob: Job? = null
    private var retryAttempt = 0
    private var retryToken = 0L
    private var generation = 0L
    private var listenedMs = 0L
    private var playedRecorded = false
    private var terminalRecorded = false
    private var wantsPlaying = false
    private var sleepJob: Job? = null
    private var playingSince: TimeSource.Monotonic.ValueTimeMark? = null
    @Volatile private var closed = false
    private var remoteActive = false
    @Volatile private var stagePreparationEnabled = stageMediaCache != null
    private val stagePreparationVersion = MutableStateFlow(0L)
    private var stagePreparationJob: Job? = null

    init {
        mutableState.value = mutableState.value.copy(displacedMoveOperationId =
            runCatching { recovery.latestMoveOperationId() }.getOrNull())
    }

    private fun fenceNow(): EngineFence = EngineFence(bridgeSessionId, state.value.queueRevision,
        state.value.occurrence, state.value.transportRevision)

    private fun checkFence(expected: EngineFence) {
        validateEngineFence(expected)
        check(fenceNow() == expected) { "Playback changed before the operation could be applied" }
    }

    override suspend fun fence(): EngineFence = withContext(dispatcher) {
        check(!closed) { "This player session has closed" }
        fenceNow()
    }

    override suspend fun capture(): EngineCapture = withContext(dispatcher) {
        check(!closed) { "This player session has closed" }
        check(activeGroup == null && preparedTransfer == null && preparingTransferOperationId == null && activatingTransferOperationId == null) {
            "Finish the current connected playback operation before moving this queue."
        }
        val current = state.value
        require(current.current == null || current.canRetainCurrent) { "The current song is not ready to move" }
        val capture = if (current.current == null) EngineCapture(fenceNow(),
            TransferQueue(emptyList(), RepeatModeV2.OFF, false), 0, false)
        else {
            val physical = activeTransferQueue?.entries
            val order = (current.index until current.queue.size).toList() +
                if (current.repeatMode == DesktopRepeatMode.ALL) (0 until current.index).toList() else emptyList()
            val stable = physical?.takeIf { it.size == current.queue.size }?.let { entries -> order.map(entries::get) }
            val cacheKey = current.queueRevision to current.occurrence
            val queue = cachedCaptureQueue?.takeIf { cachedCaptureKey == cacheKey && stable == null }
                ?: transferQueueForDesktop(current, stable).copy(shuffleEnabled = activeTransferQueue?.shuffleEnabled == true).also {
                    cachedCaptureKey = cacheKey
                    cachedCaptureQueue = it
                }
            queue.let {
                EngineCapture(fenceNow(), it,
                    current.positionMs.coerceIn(0, current.durationMs.coerceAtLeast(0)), current.playing)
            }
        }
        validateEngineCapture(capture)
        capture
    }

    override suspend fun observe(): EngineObservation = withContext(dispatcher) { observationNow() }

    override suspend fun capabilities(): Set<String> = setOf(CONNECTED_V2_CAPABILITY_MOVE, CONNECTED_V2_CAPABILITY_GROUP,
        CONNECTED_V2_CAPABILITY_QUEUE, CONNECTED_V2_CAPABILITY_GROUP_QUEUE, CONNECTED_V2_CAPABILITY_SYNC)

    private fun observationNow(): EngineObservation {
        val current = state.value
        val track = current.current
        val occurrenceId = activeTransferQueue?.entries?.getOrNull(current.index)?.id
            ?: cachedCaptureQueue?.takeIf { cachedCaptureKey == (current.queueRevision to current.occurrence) }?.entries?.firstOrNull()?.id
        val nativeState = player?.status()?.state()?.name
        return EngineObservation(
            fence = fenceNow(), currentOccurrenceId = occurrenceId,
            positionMs = current.positionMs.coerceAtLeast(0), playing = current.playing,
            ready = track != null && !current.loading && current.error == null && nativeState in setOf("PLAYING", "PAUSED"),
            recordingId = track?.let(::safeEngineRecordingId), title = track?.title?.take(128),
            artist = track?.artist?.take(128), durationMs = current.durationMs.coerceAtLeast(0),
            ended = current.ended, error = current.error?.let { "playback_error" },
        )
    }

    override suspend fun prepare(operationId: String, queue: TransferQueue, expectedTarget: EngineFence,
        group: GroupRef?): EngineObservation = withContext(dispatcher) {
        require(operationId.matches(Regex("[A-Za-z0-9_-]{1,128}"))) { "Invalid playback operation" }
        validateTransferQueue(queue)
        checkFence(expectedTarget)
        preparedTransfer?.let { existing ->
            check(existing.operationId == operationId && existing.queue == queue &&
                existing.expectedTarget == expectedTarget && existing.group == group) {
                "Another playback operation is already prepared; finish or cancel it first."
            }
            val track = existing.tracks.first()
            return@withContext observationNow().copy(currentOccurrenceId = queue.entries.first().id,
                positionMs = 0, playing = false, ready = true, error = null,
                recordingId = track.id, title = track.title.take(128), artist = track.artist.take(128),
                durationMs = track.durationMs)
        }
        check(preparingTransferOperationId == null) {
            "Another playback operation is still preparing; try again after it finishes."
        }
        check(activatingTransferOperationId == null) {
            "Another playback operation is being activated; try again after it finishes."
        }
        check(activeGroup == null || group?.groupId == activeGroup?.groupId) {
            "Leave the current Play together session before preparing a Move."
        }
        check(!closed && offline?.state?.value?.offlineOnly != true) { "Turn off Offline mode before preparing shared playback" }
        preparingTransferOperationId = operationId
        try {
            val track = portableTrack(queue.entries.first().recording)
            val resolved = provider.resolve(track) ?: error("Could not resolve ${track.title} on this device")
            check(validDesktopYouTubeSource(resolved)) { "The recording returned an unsupported audio source" }
            val stagedSource = DesktopAudioSource(resolved) { provider.resolve(track) }
            val createdFactory = factory ?: MediaPlayerFactory("--no-video", "--quiet", "--no-media-library", "--no-metadata-network-access").also { factory = it }
            val stagedPlayer = createdFactory.mediaPlayers().newMediaPlayer()
            try {
                val ready = CompletableDeferred<Unit>()
                stagedPlayer.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
                    override fun positionChanged(mediaPlayer: MediaPlayer, newPosition: Float) { ready.complete(Unit) }
                    override fun error(mediaPlayer: MediaPlayer) { ready.completeExceptionally(IllegalStateException("VLC could not prepare ${track.title}")) }
                })
                stagedPlayer.audio().setMute(true)
                check(stagedPlayer.media().play(stagedSource.uri)) { "VLC could not prepare ${track.title}" }
                withTimeout(20_000) { ready.await() }
                stagedPlayer.controls().setPause(true)
                awaitNativePaused(stagedPlayer)
                stagedPlayer.controls().setTime(0)
                stagedPlayer.audio().setMute(false)
                checkFence(expectedTarget)
                val stage = PreparedTransfer(operationId, queue, queue.entries.map { portableTrack(it.recording) },
                    stagedPlayer, stagedSource, expectedTarget, group)
                preparedTransfer = stage
                observationNow().copy(currentOccurrenceId = queue.entries.first().id, positionMs = 0, playing = false,
                    ready = true, error = null, recordingId = track.id, title = track.title.take(128),
                    artist = track.artist.take(128), durationMs = track.durationMs)
            } catch (error: Throwable) {
                stagedPlayer.release()
                stagedSource.close()
                throw error
            }
        } finally {
            if (preparingTransferOperationId == operationId) preparingTransferOperationId = null
        }
    }

    override suspend fun activate(operationId: String, positionMs: Long, play: Boolean): EngineObservation =
        activateStagedQueue(operationId, positionMs, play, preserveMoveBackup = true)

    override suspend fun activateQueueReplacement(operationId: String, positionMs: Long, play: Boolean): EngineObservation =
        activateStagedQueue(operationId, positionMs, play, preserveMoveBackup = false)

    private suspend fun activateStagedQueue(operationId: String, positionMs: Long, play: Boolean,
        preserveMoveBackup: Boolean): EngineObservation = withContext(dispatcher) {
        val candidate = preparedTransfer?.takeIf { it.operationId == operationId }
        val stage = candidate ?: error("Playback preparation expired. Try again.")
        if (fenceNow() != stage.expectedTarget) {
            discardPrepared(stage)
            error("The destination changed after preparation. Its current queue was kept.")
        }
        require(positionMs in 0..stage.queue.entries.first().recording.durationMs) { "Position is outside the current song" }
        val prior = player?.let { native ->
            NativeSlot(native, source, state.value.copy(positionMs = native.status().time().coerceAtLeast(0), playing = false), cachedLease)
        } ?: NativeSlot(null, source, state.value.copy(playing = false), cachedLease)
        var newlySavedBackupKey: String? = null
        if (stage.group == null && preserveMoveBackup) {
            val key = moveRecoveryKey(operationId)
            recovery.save(key, prior.state)
            newlySavedBackupKey = key
            displacedTransfers[operationId] = prior
        } else if (stage.group != null && activeGroup?.groupId != stage.group.groupId && stage.group.groupId !in groupBackups) {
            val key = groupRecoveryKey(stage.group)
            recovery.save(key, prior.state)
            newlySavedBackupKey = key
            groupBackups[stage.group.groupId] = prior
        }

        val oldPlayer = player
        val oldSource = source
        val oldCachedLease = cachedLease
        val oldGroup = activeGroup
        val oldTransferQueue = activeTransferQueue
        val oldIntent = state.value.playing
        oldPlayer?.controls()?.setPause(true)
        oldPlayer?.let { awaitNativePaused(it) }
        if (fenceNow() != stage.expectedTarget) {
            if (oldIntent && oldPlayer != null && oldPlayer === player && state.value.occurrence == stage.expectedTarget.occurrenceRevision &&
                state.value.queueRevision == stage.expectedTarget.queueRevision) oldPlayer.controls().play()
            newlySavedBackupKey?.let(recovery::remove)
            displacedTransfers.remove(operationId)
            stage.group?.let { ref -> if (newlySavedBackupKey == groupRecoveryKey(ref)) groupBackups.remove(ref.groupId) }
            if (preserveMoveBackup) update { it.copy(displacedMoveOperationId = recovery.latestMoveOperationId()) }
            error("The destination changed while preparing. Its current playback was kept.")
        }
        if (oldPlayer != null && oldPlayer !== prior.player) oldPlayer.release()
        if (oldSource != null && oldSource !== prior.source && oldSource !== stage.source) oldSource.close()
        load?.cancel()
        val ticket = ++generation
        player = stage.player
        source = stage.source
        cachedLease = null
        attachPlaybackEvents(stage.player, ticket)
        wantsPlaying = play
        activeTransferQueue = stage.queue
        activeGroup = stage.group
        activatingTransferOperationId = operationId
        update { it.copy(queue = stage.tracks, index = 0, playing = false, loading = false,
            positionMs = positionMs, durationMs = stage.queue.entries.first().recording.durationMs,
            error = null, occurrence = ticket, queueRevision = it.queueRevision + 1,
            transportRevision = it.transportRevision + 1,
            repeatMode = when (stage.queue.repeatMode) {
                RepeatModeV2.OFF -> DesktopRepeatMode.OFF
                RepeatModeV2.ONE -> DesktopRepeatMode.ONE
                RepeatModeV2.ALL -> DesktopRepeatMode.ALL
            }, ended = false) }
        stage.player.controls().setTime(positionMs)
        if (play) stage.player.controls().play() else stage.player.controls().setPause(true)
        preparedTransfer = null
        try {
            if (play) withTimeout(15_000) {
                while (!stage.player.status().isPlaying || generation != ticket) delay(25)
            }
            else withTimeout(5_000) { awaitNativePaused(stage.player) }
        } catch (error: Throwable) {
            // Preserve the original independent slot, and never strand a failed group replacement.
            stage.player.controls().setPause(true)
            stage.player.release()
            if (stage.source !== prior.source) stage.source.close()
            player = prior.player
            source = prior.source
            cachedLease = prior.cachedLease
            activeTransferQueue = oldTransferQueue
            activeGroup = oldGroup
            if (prior.player != null) {
                val restoreTicket = ++generation
                attachPlaybackEvents(prior.player, restoreTicket)
                prior.player.controls().setTime(prior.state.positionMs)
                prior.player.controls().setPause(true)
                update { prior.state.copy(playing = false, loading = false, occurrence = restoreTicket,
                    queueRevision = it.queueRevision + 1, transportRevision = it.transportRevision + 1) }
            } else {
                update { prior.state.copy(playing = false, loading = false, ended = false,
                    queueRevision = it.queueRevision + 1, transportRevision = it.transportRevision + 1) }
            }
            if (stage.group == null && preserveMoveBackup) {
                displacedTransfers.remove(operationId)
                recovery.remove(moveRecoveryKey(operationId))
                update { it.copy(displacedMoveOperationId = recovery.latestMoveOperationId()) }
            }
            activatingTransferOperationId = null
            throw IllegalStateException("The new player could not start; the previous queue was restored paused.", error)
        }
        if (stage.group != null && groupBackups[stage.group.groupId]?.player !== oldPlayer) {
            oldPlayer?.release()
            if (oldSource !== stage.source) oldSource?.close()
            if (oldCachedLease !== cachedLease) oldCachedLease?.close()
        }
        activatingTransferOperationId = null
        if (stage.group == null && preserveMoveBackup) update { it.copy(displacedMoveOperationId = recovery.latestMoveOperationId()) }
        observationNow().copy(currentOccurrenceId = stage.queue.entries.first().id, ready = true,
            positionMs = stage.player.status().time().coerceAtLeast(0), playing = stage.player.status().isPlaying)
    }

    override suspend fun applyGroupTransport(ref: GroupRef, expectedOccurrenceId: String, positionMs: Long,
        play: Boolean, ended: Boolean): EngineObservation = withContext(dispatcher) {
        check(activeGroup == ref) { "This player is no longer in that Play together session" }
        val queue = activeTransferQueue ?: error("The shared queue is unavailable")
        val current = queue.entries.firstOrNull() ?: error("The shared queue is empty")
        check(current.id == expectedOccurrenceId) { "The shared song changed before the command arrived" }
        val native = player ?: error("The group player is unavailable")
        require(positionMs in 0..current.recording.durationMs) { "Position is outside the shared song" }
        native.controls().setTime(positionMs)
        wantsPlaying = play && !ended
        if (wantsPlaying) native.controls().play() else native.controls().setPause(true)
        update { it.copy(positionMs = positionMs, playing = false, ended = ended,
            transportRevision = it.transportRevision + 1) }
        if (wantsPlaying) withTimeout(15_000) { while (!native.status().isPlaying) delay(25) }
        else awaitNativePaused(native)
        observationNow().copy(currentOccurrenceId = current.id, positionMs = native.status().time().coerceAtLeast(0),
            playing = native.status().isPlaying, ended = ended, ready = true)
    }

    override suspend fun pauseIfUnchanged(expectedSource: EngineFence): EngineObservation? = withContext(dispatcher) {
        if (closed || activeGroup != null || fenceNow() != expectedSource) return@withContext null
        val active = player ?: return@withContext null
        active.controls().setPause(true)
        awaitNativePaused(active)
        if (fenceNow() != expectedSource) return@withContext null
        wantsPlaying = false
        stopCounting()
        update { it.copy(playing = false, transportRevision = it.transportRevision + 1) }
        observationNow().copy(playing = false)
    }

    override suspend fun abort(operationId: String): Unit = withContext(dispatcher) {
        preparedTransfer?.takeIf { it.operationId == operationId }?.let(::discardPrepared)
    }

    override suspend fun restoreDisplacedPaused(operationId: String): EngineObservation = withContext(dispatcher) {
        check(activeGroup == null && preparedTransfer == null && preparingTransferOperationId == null && activatingTransferOperationId == null) {
            "Leave Play together or finish connected playback before restoring the previous queue."
        }
        val backup = displacedTransfers[operationId]
            ?: recovery.restore(moveRecoveryKey(operationId))?.let { NativeSlot(null, null, it) }
            ?: error("The displaced player state is no longer available")
        restoreSlotPaused(backup)
        displacedTransfers.remove(operationId)
        recovery.remove(moveRecoveryKey(operationId))
        update { state -> state.copy(displacedMoveOperationId = recovery.latestMoveOperationId()) }
        observationNow()
    }

    suspend fun restoreLatestDisplacedPaused(): EngineObservation = withContext(dispatcher) {
        check(activeGroup == null && preparedTransfer == null && preparingTransferOperationId == null && activatingTransferOperationId == null) {
            "Leave Play together or finish connected playback before restoring the previous queue."
        }
        val operationId = recovery.latestMoveOperationId()
            ?: error("There is no saved destination queue to restore")
        restoreDisplacedPaused(operationId)
    }

    override suspend fun leaveGroupPaused(groupId: String, epoch: Long): EngineObservation = withContext(dispatcher) {
        val ref = GroupRef(groupId, epoch)
        val active = activeGroup
        if (active != null) check(active == ref) { "This player is no longer in that Play together session" }
        val stage = preparedTransfer
        if (stage != null) check(stage.group == ref) { "This player has a different playback stage" }
        check(preparingTransferOperationId == null && activatingTransferOperationId == null) {
            "Playback preparation is still in progress; retry leaving after it finishes"
        }
        if (active == ref) {
            stage?.let(::discardPrepared)
            val backup = groupBackups.remove(groupId)
                ?: recovery.restore(groupRecoveryKey(ref))
                    ?.let { NativeSlot(null, null, it) }
                ?: error("The independent player state is no longer available")
            return@withContext restoreSlotPaused(backup).also { recovery.remove(groupRecoveryKey(ref)) }
        }
        if (stage != null) {
            discardPrepared(stage)
            val current = player
            current?.controls()?.setPause(true)
            current?.let { awaitNativePaused(it) }
            wantsPlaying = false
            stopCounting()
            update { it.copy(playing = false, transportRevision = it.transportRevision + 1) }
            return@withContext observationNow().copy(playing = false)
        }
        // No active group or matching stage means this is an idempotent retry. Do not
        // consume a group-id-only backup here: it may belong to a newer epoch.
        observationNow()
    }

    private suspend fun restoreSlotPaused(backup: NativeSlot): EngineObservation {
        val currentPlayer = player
        val currentSource = source
        val currentCachedLease = cachedLease
        if (currentPlayer !== backup.player) currentPlayer?.release()
        if (currentSource !== backup.source) currentSource?.close()
        if (currentCachedLease !== backup.cachedLease) currentCachedLease?.close()
        load?.cancel()
        generation++
        val nextQueueRevision = state.value.queueRevision + 1
        val nextTransportRevision = state.value.transportRevision + 1
        player = backup.player
        source = backup.source
        cachedLease = backup.cachedLease
        activeGroup = null
        activeTransferQueue = null
        wantsPlaying = false
        if (backup.player == null) {
            if (backup.state.current == null) update { backup.state.copy(playing = false, loading = false,
                occurrence = generation, queueRevision = nextQueueRevision, transportRevision = nextTransportRevision) }
            else {
                val restored = backup.state
                update { restored.copy(playing = false, loading = true, occurrence = generation,
                    queueRevision = nextQueueRevision, transportRevision = nextTransportRevision) }
                start(restored.queue, restored.index, requestedPositionMs = restored.positionMs, playOnStart = false)
                load?.join()
                player?.let { awaitNativePaused(it) }
                check(state.value.error == null && state.value.current == restored.current && !state.value.playing && observationNow().ready) {
                    state.value.error ?: "The independent queue could not be restored paused"
                }
            }
        } else {
            attachPlaybackEvents(backup.player, generation)
            backup.player.controls().setPause(true)
            backup.player.controls().setTime(backup.state.positionMs)
            update { backup.state.copy(playing = false, loading = false, ended = false, occurrence = generation,
                queueRevision = nextQueueRevision, transportRevision = nextTransportRevision) }
        }
        return observationNow().copy(playing = false)
    }

    private fun moveRecoveryKey(operationId: String) = "move:$operationId"
    private fun groupRecoveryKey(ref: GroupRef) = "group:${ref.groupId}"

    private suspend fun awaitNativePaused(native: MediaPlayer) {
        withTimeout(5_000) {
            while (native.status().isPlaying || native.status().state().name !in setOf("PAUSED", "NOTHING_SPECIAL", "STOPPED")) delay(25)
        }
    }

    private fun discardPrepared(stage: PreparedTransfer) {
        if (preparedTransfer === stage) preparedTransfer = null
        stage.player.release()
        stage.source.close()
    }

    private fun discardBackups() {
        (displacedTransfers.values + groupBackups.values).distinctBy { it.player }.forEach { slot ->
            if (slot.player != null && slot.player !== player) runCatching { slot.player.release() }
            if (slot.source != null && slot.source !== source) runCatching { slot.source.close() }
            if (slot.cachedLease != null && slot.cachedLease !== cachedLease) runCatching { slot.cachedLease.close() }
        }
        displacedTransfers.clear()
        groupBackups.clear()
    }

    init { offline?.let { repository -> scope.launch {
        repository.state.collect { settings ->
            stagePreparationVersion.value++
            if (settings.offlineOnly && remoteActive) {
                ++generation; load?.cancel(); wantsPlaying = false; record("INTERRUPTED")
                source?.close(); source = null; remoteActive = false
                player?.controls()?.stop()
                update { it.copy(playing = false, loading = false, error = "Offline mode is enabled. Choose downloaded music or a local file.") }
            }
        }
    } }
        if (stageMediaCache != null) scope.launch {
            combine(state, stagePreparationVersion) { playback, version -> playback to version }
                .distinctUntilChangedBy { (playback, version) ->
                    stagePreparationFlowKey(playback, version, stagePreparationEnabled, wantsPlaying,
                        offline?.state?.value?.offlineOnly == true, activeGroup != null)
                }.collectLatest { (playback, _) ->
                val fence = stagePreparationFence(playback, stagePreparationEnabled, wantsPlaying,
                    offline?.state?.value?.offlineOnly == true)
                val eligible = stagePreparationEnabled && activeGroup == null && playback.current != null &&
                    !playback.ended && offline?.state?.value?.offlineOnly != true
                val shouldPrepare = shouldPrepareStageMedia(playback, stagePreparationEnabled, wantsPlaying,
                    offline?.state?.value?.offlineOnly == true, activeGroup != null)
                val window = if (eligible) stagePreparationWindow(playback).filter(::stageCacheableTrack) else emptyList()
                val preparationOrder = if (shouldPrepare) stagePreparationPriority(playback).filter(::stageCacheableTrack) else emptyList()
                runCatching { stageMediaCache?.reconcile(window.mapTo(mutableSetOf()) { it.id }) }
                if (shouldPrepare) {
                    preparationOrder.forEach { track ->
                        currentCoroutineContext().ensureActive()
                        if (!stagePreparationFenceIsCurrent(fence, state.value, stagePreparationEnabled, wantsPlaying,
                                offline?.state?.value?.offlineOnly == true) || !stagePreparationEnabled ||
                            !wantsPlaying || activeGroup != null || offline?.state?.value?.offlineOnly == true) return@collectLatest
                        try {
                            withContext(Dispatchers.IO) { stageMediaCache?.prepare(track)?.close() }
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) {
                            if (!stagePreparationFenceIsCurrent(fence, state.value, stagePreparationEnabled, wantsPlaying,
                                    offline?.state?.value?.offlineOnly == true)) return@collectLatest
                        }
                    }
                }
            }
        }
    }

    internal fun setStagePreparationEnabled(enabled: Boolean) {
        if (stageMediaCache == null || closed || stagePreparationEnabled == enabled) return
        stagePreparationEnabled = enabled
        stagePreparationVersion.value++
    }

    private fun update(transform: (DesktopPlaybackState) -> DesktopPlaybackState) { mutableState.value = transform(mutableState.value) }

    private fun nativePlayer(ticket: Long): MediaPlayer {
        player?.let { return it }
        val createdFactory = factory ?: MediaPlayerFactory("--no-video", "--quiet", "--no-media-library", "--no-metadata-network-access")
        factory = createdFactory
        return createdFactory.mediaPlayers().newMediaPlayer().also { created ->
            player = created
            attachPlaybackEvents(created, ticket)
        }
    }

    private fun attachPlaybackEvents(created: MediaPlayer, ticket: Long) {
        fun event(mediaPlayer: MediaPlayer, action: () -> Unit) {
            scope.launch { if (generation == ticket && player === mediaPlayer && !closed) action() }
        }
        created.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
                override fun playing(mediaPlayer: MediaPlayer) { event(mediaPlayer) {
                    if (!wantsPlaying) player?.controls()?.setPause(true)
                    else if (!state.value.loading && state.value.current != null) {
                        cancelPlaybackRetry()
                        if (playingSince == null) playingSince = TimeSource.Monotonic.markNow()
                        recordStart()
                        update { it.copy(playing = true, error = null) }
                    }
                } }
                override fun paused(mediaPlayer: MediaPlayer) { event(mediaPlayer) { stopCounting(); update { it.copy(playing = false) } } }
                override fun buffering(mediaPlayer: MediaPlayer, newCache: Float) { event(mediaPlayer) {
                    if (newCache < 100f) { stopCounting(); update { it.copy(playing = false) } }
                    else if (wantsPlaying && !state.value.loading && player?.status()?.isPlaying == true) {
                        if (playingSince == null) playingSince = TimeSource.Monotonic.markNow()
                        recordStart()
                        update { it.copy(playing = true) }
                    }
                } }
                override fun timeChanged(mediaPlayer: MediaPlayer, newTime: Long) { event(mediaPlayer) { update { it.copy(positionMs = newTime.coerceAtLeast(0)) } } }
                override fun lengthChanged(mediaPlayer: MediaPlayer, newLength: Long) { event(mediaPlayer) { update { it.copy(durationMs = newLength.coerceAtLeast(0)) } } }
                override fun finished(mediaPlayer: MediaPlayer) { event(mediaPlayer) {
                    if (!state.value.loading) {
                        record("COMPLETED")
                        val next = when {
                            activeGroup != null -> -1
                            state.value.repeatMode == DesktopRepeatMode.ONE -> state.value.index
                            state.value.repeatMode == DesktopRepeatMode.ALL -> (state.value.index + 1) % state.value.queue.size
                            else -> state.value.index + 1
                        }
                        if (next in state.value.queue.indices) start(state.value.queue, next, preserveBridgeQueue = true)
                        else update { it.copy(playing = false, ended = true, positionMs = it.durationMs) }
                    }
                } }
                override fun error(mediaPlayer: MediaPlayer) { event(mediaPlayer) {
                    if (!state.value.loading) {
                        val message = "Audio could not play. Try another recording or check your connection."
                        val retrying = schedulePlaybackRetry(ticket, source?.terminalResponseCode)
                        if (retrying) stopCounting() else record("ERROR")
                        update { it.copy(playing = false, loading = false, error = message) }
                    }
                } }
            })
    }

    fun play(tracks: List<Track>, index: Int = 0) {
        if (closed || index !in tracks.indices || tracks.size > 10_000) return
        val snapshot = tracks.toList()
        scope.launch { if (activeGroup == null) { record("SKIPPED"); start(snapshot, index) } }
    }

    private fun start(tracks: List<Track>, index: Int, preserveBridgeQueue: Boolean = false,
        requestedPositionMs: Long = 0, playOnStart: Boolean = true, automaticRetry: Boolean = false) {
        if (!automaticRetry) {
            retryToken++
            retryJob?.cancel()
            retryJob = null
            retryAttempt = 0
        }
        stagePreparationVersion.value++
        load?.cancel()
        val ticket = ++generation
        if (!preserveBridgeQueue) { activeGroup = null; activeTransferQueue = null; discardBackups() }
        wantsPlaying = playOnStart
        update { it.copy(queue = tracks, index = index, playing = false, retrying = false, loading = true, ended = false,
            positionMs = requestedPositionMs.coerceAtLeast(0), durationMs = tracks[index].durationMs,
            error = if (automaticRetry) it.error else null,
            occurrence = if (automaticRetry) it.occurrence else ticket,
            queueRevision = if (automaticRetry) it.queueRevision else it.queueRevision + 1,
            transportRevision = if (automaticRetry) it.transportRevision + 1 else it.transportRevision) }
        player?.controls()?.stop(); player?.release(); player = null
        source?.close(); source = null
        cachedLease?.close(); cachedLease = null
        remoteActive = false
        if (automaticRetry) stopCounting()
        else { listenedMs = 0; playingSince = null; playedRecorded = false; terminalRecorded = false }
        load = scope.launch {
            try {
                val track = tracks[index]
                val saved = offline?.savedFile(track)
                val locator = if (saved != null) saved.absolutePath else when (track.provider) {
                    "local" -> localAudioFile(track).absolutePath
                    "youtube" -> {
                        check(offline?.state?.value?.offlineOnly != true) { "Offline mode is enabled" }
                        val cached = if (stagePreparationEnabled) runCatching { stageMediaCache?.pin(track.id) }.getOrNull() else null
                        if (cached != null) {
                            cachedLease = cached
                            remoteActive = false
                            cached.file.absolutePath
                        } else {
                            remoteActive = true
                            val resolved = provider.resolve(track) ?: error("Recording has no playable audio")
                            ensureActive()
                            if (generation != ticket) return@launch
                            DesktopAudioSource(resolved) { provider.resolve(track) }.also { source = it }.uri
                        }
                    }
                    else -> error("This provider is not supported on desktop yet")
                }
                ensureActive()
                if (generation != ticket) return@launch
                val native = nativePlayer(ticket)
                native.audio().setVolume((state.value.volume * 100).toInt())
                // Native callbacks are queued onto this dispatcher after the loading flag is cleared.
                check(if (wantsPlaying) native.media().play(locator) else native.media().play(locator, ":start-paused")) { "VLC could not start playback" }
                if (requestedPositionMs > 0) native.controls().setTime(requestedPositionMs)
                update { it.copy(loading = false) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Throwable) {
                if (generation == ticket) {
                    val message =
                    if (error is UnsatisfiedLinkError || error is NoClassDefFoundError) "Install 64-bit VLC 3, then restart Echo to enable playback."
                    else if (offline?.state?.value?.offlineOnly == true) "Offline mode is enabled. Choose downloaded music or a local file."
                    else if (error is dev.echo.data.provider.YouTubeRequestException) error.message
                    else "Could not start audio. Check that VLC 3 is installed and the recording is available."
                    val retrying = isTransientYouTubeFailure(error) && schedulePlaybackRetry(ticket, source?.terminalResponseCode)
                    if (!retrying) record("ERROR") else stopCounting()
                    update { it.copy(playing = false, loading = false, error = message) }
                }
            }
        }
    }

    private fun isTransientYouTubeFailure(error: Throwable): Boolean {
        if (state.value.current?.provider != "youtube") return false
        val causes = generateSequence(error) { it.cause }
        val providerErrors = causes.filterIsInstance<dev.echo.data.provider.YouTubeRequestException>().toList()
        if (providerErrors.any { !it.retryable }) return false
        return providerErrors.any { it.retryable } || causes.any { it is java.io.IOException }
    }

    private fun schedulePlaybackRetry(ticket: Long, responseCode: Int?): Boolean {
        val current = state.value
        val track = current.current ?: return false
        val failedSource = source
        val nextAttempt = retryAttempt + 1
        if (closed || !wantsPlaying || activeGroup != null || !remoteActive || current.current?.provider != "youtube" ||
            !shouldRetryDesktopPlayback(boundTransientPlaybackRetries, nextAttempt, responseCode)) {
            cancelPlaybackRetry()
            return false
        }
        val occurrence = current.occurrence
        val trackId = track.id
        retryAttempt = nextAttempt
        val delayMs = desktopPlaybackRetryDelayMs(retryAttempt)
        val attempt = ++retryToken
        retryJob?.cancel()
        retryJob = scope.launch {
            delay(delayMs)
            if (!desktopPlaybackRetryIsCurrent(attempt, retryToken)) return@launch
            val latest = state.value
            if (closed || !wantsPlaying || generation != ticket || activeGroup != null || latest.occurrence != occurrence ||
                latest.current?.id != trackId || offline?.state?.value?.offlineOnly == true ||
                failedSource?.terminalResponseCode?.let { it in 400..499 } == true) {
                if (desktopPlaybackRetryIsCurrent(attempt, retryToken) && generation == ticket) {
                    retryJob = null
                    update { finishDesktopPlaybackRetry(it, trackId, occurrence) }
                }
                return@launch
            }
            if (!desktopPlaybackRetryIsCurrent(attempt, retryToken)) return@launch
            retryJob = null
            start(latest.queue, latest.index, preserveBridgeQueue = true,
                requestedPositionMs = latest.positionMs, automaticRetry = true)
        }
        update { it.copy(retrying = true) }
        return true
    }

    private fun cancelPlaybackRetry() {
        retryToken++
        retryJob?.cancel()
        retryJob = null
        retryAttempt = 0
        if (state.value.retrying) update { it.copy(retrying = false) }
    }

    fun toggle() { if (!closed) scope.launch { if (!state.value.loading) setPlayingNow(!desktopPlaybackIsActive(state.value)) } }

    /** Pause local output before Stage switches to its independent simulated playback queue. */
    internal suspend fun pauseForStageTransition(): Boolean = withContext(dispatcher) {
        check(!closed) { "This player session has closed" }
        check(activeGroup == null) { "Leave Play together before switching Stage playback" }
        setStagePreparationEnabled(false)
        val shouldResume = desktopPlaybackHasPlayIntent(state.value, wantsPlaying)
        wantsPlaying = false
        stagePreparationVersion.value++
        cancelPlaybackRetry()
        if (state.value.loading) {
            ++generation
            load?.cancel()
            load = null
            remoteActive = false
            stopCounting()
            source?.close(); source = null
            player?.controls()?.stop(); player?.release(); player = null
            cachedLease?.close(); cachedLease = null
            update { pausedForStageTransition(it) }
        } else {
            setPlayingNow(false)
        }
        shouldResume
    }

    /** Resume a native queue after a Stage simulation transition failed. */
    internal suspend fun resumeAfterStageTransitionFailure(shouldResume: Boolean) = withContext(dispatcher) {
        if (!shouldResume || closed || activeGroup != null) return@withContext
        val current = state.value
        if (current.current == null || current.loading || current.playing) return@withContext
        setStagePreparationEnabled(true)
        wantsPlaying = true
        start(current.queue, current.index, preserveBridgeQueue = true,
            requestedPositionMs = current.positionMs, automaticRetry = true)
    }

    private fun setPlayingNow(playing: Boolean) {
        if (activeGroup != null) return
        if (wantsPlaying != playing) stagePreparationVersion.value++
        val wasActive = desktopPlaybackIsActive(state.value)
        if (!playing) cancelPlaybackRetry()
        if (wasActive != playing) update { it.copy(transportRevision = it.transportRevision + 1) }
        if (state.value.loading) { wantsPlaying = playing; stagePreparationVersion.value++; return }
        if (!playing) { wantsPlaying = false; stagePreparationVersion.value++; stopCounting(); player?.controls()?.setPause(true); update { it.copy(playing = false, retrying = false) } }
        else if (state.value.current != null && !state.value.playing) {
            wantsPlaying = true
            if (state.value.error != null || state.value.positionMs >= state.value.durationMs && state.value.durationMs > 0)
                start(state.value.queue, state.value.index, requestedPositionMs = state.value.positionMs)
            else if (desktopPlaybackNeedsReload(state.value, player != null))
                start(state.value.queue, state.value.index, preserveBridgeQueue = true,
                    requestedPositionMs = state.value.positionMs, automaticRetry = true)
            else player?.controls()?.play()
        }
    }
    fun next() { if (!closed) scope.launch { nextNow() } }
    private fun nextNow() {
        if (activeGroup != null) return
        val next = if (state.value.index + 1 < state.value.queue.size) state.value.index + 1
            else if (state.value.repeatMode == DesktopRepeatMode.ALL && state.value.queue.isNotEmpty()) 0 else -1
        if (next >= 0) { record("SKIPPED"); start(state.value.queue, next, preserveBridgeQueue = true) }
    }
    fun previous() { if (!closed) scope.launch { previousNow() } }
    private fun previousNow() {
        if (activeGroup != null) return
        if (state.value.positionMs > 3000) seekNow(0)
        else if (state.value.index > 0) { record("SKIPPED"); start(state.value.queue, state.value.index - 1, preserveBridgeQueue = true) }
        else if (state.value.repeatMode == DesktopRepeatMode.ALL && state.value.queue.isNotEmpty()) {
            record("SKIPPED"); start(state.value.queue, state.value.queue.lastIndex, preserveBridgeQueue = true)
        }
    }

    internal suspend fun executeConnectedCommand(command: ConnectedPlaybackCommand) = withContext(dispatcher) {
        check(activeGroup == null) { "This player is following a shared queue; use the group controls" }
        val current = state.value
        check(!closed && current.current != null && current.occurrence.toString() == command.expectedTrackRevision &&
            current.queueRevision.toString() == command.expectedQueueRevision) { "Playback changed before the command arrived" }
        when (command.action) {
            ConnectedPlaybackAction.PLAY -> setPlayingNow(true)
            ConnectedPlaybackAction.PAUSE -> setPlayingNow(false)
            ConnectedPlaybackAction.NEXT -> nextNow()
            ConnectedPlaybackAction.PREVIOUS -> previousNow()
            ConnectedPlaybackAction.SEEK -> {
                require(command.positionMs in 0..current.durationMs) { "Seek position is outside the song" }
                seekNow(command.positionMs)
            }
        }
    }
    fun seek(positionMs: Long) { if (!closed) scope.launch {
        if (!state.value.loading && state.value.durationMs > 0) seekNow(positionMs)
    } }
    private fun seekNow(positionMs: Long) {
        if (activeGroup != null) return
        val native = player ?: return
        val target = positionMs.coerceIn(0, state.value.durationMs.coerceAtLeast(0))
        native.controls().setTime(target)
        // VLC does not emit timeChanged while paused; resume callbacks reconcile the requested position.
        update { it.copy(positionMs = target, transportRevision = it.transportRevision + 1) }
    }
    fun setVolume(volume: Float) { if (!closed && volume.isFinite()) scope.launch {
        val bounded = volume.coerceIn(0f, 1f)
        player?.audio()?.setVolume((bounded * 100).toInt())
        update { it.copy(volume = bounded) }
    } }
    fun searchSelected(track: Track) { if (!closed && playableDesktopTrack(track)) scope.launch {
        if (activeGroup != null) return@launch
        val upcoming = upcomingDesktopTracks(state.value)
        if (upcoming.size < 10_000) { record("SKIPPED"); start(listOf(track) + upcoming, 0) }
    } }
    fun append(items: List<Track>, next: Boolean = false) {
        if (closed || items.isEmpty() || items.size > 5000 || !items.all(::playableDesktopTrack)) return
        val snapshot = items.toList()
        scope.launch {
            if (activeGroup != null) return@launch
            val current = state.value.current
            if (current == null || state.value.ended) { record("INTERRUPTED"); start(snapshot, 0) }
            else {
                appendedDesktopQueue(state.value, snapshot, next)?.let { activeTransferQueue = null; mutableState.value = it }
            }
        }
    }
    suspend fun applySmartQueue(items: List<Track>, expectedOccurrence: Long, anchorId: String?,
        expectedQueueRevision: Long? = null): Boolean {
        if (closed || activeGroup != null) return false
        val snapshot = items.toList()
        return withContext(dispatcher) {
            val replacement = retainedDesktopQueue(state.value, snapshot, expectedOccurrence, anchorId, expectedQueueRevision) ?: return@withContext false
            if (anchorId != null) { activeTransferQueue = null; mutableState.value = replacement }
            else { record("INTERRUPTED"); start(replacement.queue, 0) }
            true
        }
    }
    fun setRepeatMode(mode: DesktopRepeatMode) { if (!closed) scope.launch { if (activeGroup == null) update { it.copy(repeatMode = mode, queueRevision = it.queueRevision + 1) } } }
    fun setSleepTimer(minutes: Int?) {
        require(minutes == null || minutes in setOf(15, 30, 45, 60)) { "Choose a supported sleep duration" }
        setSleepTimerMillis(minutes?.times(60_000L))
    }
    internal fun setSleepTimerMillis(durationMs: Long?) {
        require(durationMs == null || durationMs in 1L..3_600_000L)
        if (closed) return
        scope.launch {
            sleepJob?.cancel()
            update { it.copy(sleepRemainingMs = durationMs) }
            sleepJob = durationMs?.let { duration -> scope.launch {
                val started = TimeSource.Monotonic.markNow()
                while (isActive) {
                    val remaining = (duration - started.elapsedNow().inWholeMilliseconds).coerceAtLeast(0)
                    if (remaining == 0L) {
                        if (activeGroup != null) { update { it.copy(sleepRemainingMs = null) }; break }
                        wantsPlaying = false
                        stopCounting()
                        player?.controls()?.setPause(true)
                        update { it.copy(playing = false, sleepRemainingMs = null) }
                        break
                    }
                    update { it.copy(sleepRemainingMs = remaining) }
                    delay(minOf(remaining, 1000L))
                }
            } }
        }
    }
    fun shuffleUpcoming() { if (!closed) scope.launch {
        if (activeGroup != null) return@launch
        val current = state.value.current ?: return@launch
        activeTransferQueue = null
        update { it.copy(queue = listOf(current) + upcomingDesktopTracks(it).shuffled(), index = 0, queueRevision = it.queueRevision + 1) }
    } }
    fun clearUpcoming() { if (!closed) scope.launch {
        if (activeGroup != null) return@launch
        val current = state.value.current ?: return@launch
        activeTransferQueue = null
        update { it.copy(queue = listOf(current), index = 0, queueRevision = it.queueRevision + 1) }
    } }
    suspend fun removeUpcoming(index: Int, expectedOccurrence: Long, expectedQueueRevision: Long): Boolean {
        if (closed || activeGroup != null) return false
        return withContext(dispatcher) {
            mutableState.value = editDesktopUpcoming(state.value, index, null, expectedOccurrence, expectedQueueRevision) ?: return@withContext false
            activeTransferQueue = null
            true
        }
    }
    suspend fun moveUpcoming(from: Int, to: Int, expectedOccurrence: Long, expectedQueueRevision: Long): Boolean {
        if (closed || activeGroup != null) return false
        return withContext(dispatcher) {
            mutableState.value = editDesktopUpcoming(state.value, from, to, expectedOccurrence, expectedQueueRevision) ?: return@withContext false
            activeTransferQueue = null
            true
        }
    }
    suspend fun jumpTo(index: Int, expectedQueueRevision: Long): Boolean {
        if (closed || activeGroup != null) return false
        return withContext(dispatcher) {
            if (state.value.queueRevision != expectedQueueRevision || index !in state.value.queue.indices) return@withContext false
            if (index != state.value.index || state.value.ended) { record("SKIPPED"); start(state.value.queue, index) }
            true
        }
    }
    private fun stopCounting() {
        playingSince?.let { listenedMs += it.elapsedNow().inWholeMilliseconds.coerceAtLeast(0) }
        playingSince = null
    }
    private fun record(event: String) {
        stopCounting()
        val track = state.value.current
        if (track != null && !terminalRecorded && (playedRecorded || event == "ERROR")) {
            terminalRecorded = true
            runCatching { onHistory(track, event, listenedMs) }.onFailure {
                update { it.copy(error = "Playback continued, but listening history could not be saved.") }
            }
            listenedMs = 0
        }
    }
    private fun recordStart() {
        if (playedRecorded) return
        playedRecorded = true
        state.value.current?.let { track -> runCatching { onHistory(track, "PLAYED", 0) }.onFailure {
            update { it.copy(error = "Playback continued, but listening history could not be saved.") }
        } }
    }
    override fun close() {
        if (closed) return
        closed = true
        runBlocking { withContext(dispatcher) {
            ++generation; load?.cancel(); cancelPlaybackRetry(); record("INTERRUPTED")
            preparedTransfer?.let(::discardPrepared)
            discardBackups()
            player?.controls()?.stop(); player?.release(); player = null
            source?.close(); source = null
            cachedLease?.close(); cachedLease = null
            factory?.release(); factory = null
            stageMediaCache?.close()
            scope.cancel()
        } }
        dispatcher.close()
    }
}

private fun stageCacheableTrack(track: Track): Boolean = track.provider == "youtube" &&
    track.id.matches(Regex("youtube:[A-Za-z0-9_-]{11}"))

private fun playableDesktopTrack(track: Track) = track.sourceUri != null && track.provider in setOf("local", "youtube")

internal fun localAudioFile(track: Track): File {
    val uri = java.net.URI(track.sourceUri ?: error("Local audio path is missing"))
    require(uri.scheme == "file" && uri.host.isNullOrEmpty()) { "Choose a local audio file" }
    return File(uri).also { require(it.isFile && it.canRead()) { "Local audio file is missing or unreadable" } }
}
