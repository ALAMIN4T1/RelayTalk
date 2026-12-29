package com.example.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.content.ContextCompat
import com.example.core.EventLogger
import com.example.core.ImaAdpcmCodec
import com.example.core.LogCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

data class RecordedVoiceClip(
    val streamId: String,
    val adpcmBytes: ByteArray,
    val sampleRate: Int,
    val durationMs: Long,
    val waveform: List<Float>
)

data class LiveVoiceChunk(
    val streamId: String,
    val seq: Int,
    val adpcmBytes: ByteArray,
    val sampleRate: Int,
    val isFinal: Boolean,
    val totalDurationMs: Long
)

data class PlaybackRequest(
    val clipId: String,
    val senderName: String,
    val adpcmBytes: ByteArray,
    val sampleRate: Int = VoiceAudioManager.SAMPLE_RATE,
    val playIncomingChime: Boolean = false
)

data class LiveChunkPlaybackRequest(
    val streamId: String,
    val seq: Int,
    val senderName: String,
    val pcmSamples: ShortArray,
    val sampleRate: Int = VoiceAudioManager.SAMPLE_RATE,
    val isFinal: Boolean = false
)

/**
 * Real-time walkie-talkie audio engine:
 * - Emits live ~320 ms ADPCM chunks while holding Talk so teammates hear you immediately.
 * - Plays incoming live chunks AND complete voice clips automatically with WakeLock + AudioFocus,
 *   even when the app is in the background or the screen is off.
 * - Properly drains AudioTrack buffers so the tail of every message is never cut off.
 */
class VoiceAudioManager(
    private val context: Context,
    private val logger: EventLogger
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _recordingElapsedMs = MutableStateFlow(0L)
    val recordingElapsedMs: StateFlow<Long> = _recordingElapsedMs.asStateFlow()

    private val _liveAmplitude = MutableStateFlow(0f)
    val liveAmplitude: StateFlow<Float> = _liveAmplitude.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isLiveReceiving = MutableStateFlow(false)
    val isLiveReceiving: StateFlow<Boolean> = _isLiveReceiving.asStateFlow()

    private val _playingClipId = MutableStateFlow<String?>(null)
    val playingClipId: StateFlow<String?> = _playingClipId.asStateFlow()

    private val _playingSenderName = MutableStateFlow<String?>(null)
    val playingSenderName: StateFlow<String?> = _playingSenderName.asStateFlow()

    private val _playingProgress = MutableStateFlow(0f)
    val playingProgress: StateFlow<Float> = _playingProgress.asStateFlow()

    private val _lowVolumeWarning = MutableStateFlow(false)
    val lowVolumeWarning: StateFlow<Boolean> = _lowVolumeWarning.asStateFlow()

    private val _isInExternalCall = MutableStateFlow(false)
    val isInExternalCall: StateFlow<Boolean> = _isInExternalCall.asStateFlow()

    private val _isAlarmRinging = MutableStateFlow(false)
    val isAlarmRinging: StateFlow<Boolean> = _isAlarmRinging.asStateFlow()

    private val _isMicTesting = MutableStateFlow(false)
    val isMicTesting: StateFlow<Boolean> = _isMicTesting.asStateFlow()

    private val _micTestLevel = MutableStateFlow(0f)
    val micTestLevel: StateFlow<Float> = _micTestLevel.asStateFlow()

    private var recordJob: Job? = null
    private var micTestJob: Job? = null
    private var alarmSirenJob: Job? = null
    private var activeRecorder: AudioRecord? = null
    private var activeTrack: AudioTrack? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var echoCanceler: AcousticEchoCanceler? = null

    private var liveTrack: AudioTrack? = null
    private var liveStreamId: String? = null
    private var liveSenderName: String? = null
    private var liveFramesWritten: Long = 0L
    private var liveIdleCloseJob: Job? = null
    private val liveMutex = Mutex()

    private var playbackWakeLock: PowerManager.WakeLock? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var audioFocusHeld = false
    private var modeChangedListener: Any? = null

    @Volatile private var cancelRequested = false
    @Volatile private var stopRequested = false
    @Volatile private var micGain: Float = 1.3f
    @Volatile private var noiseSuppressionEnabled: Boolean = true
    @Volatile private var echoCancellationEnabled: Boolean = true
    @Volatile private var speakerphoneMode: Boolean = true
    @Volatile private var alarmVolumePercent: Int = 100
    @Volatile private var voiceVolumePercent: Int = 85

    private val playbackQueue = Channel<PlaybackRequest>(Channel.UNLIMITED)
    private val liveChunkQueue = Channel<LiveChunkPlaybackRequest>(Channel.UNLIMITED)
    private var rogerBeepEnabled = true

    init {
        refreshVolumeState()
        registerCallStateMonitor()
        scope.launch {
            while (isActive) {
                refreshExternalCallState()
                delay(1_200L)
            }
        }
        scope.launch {
            for (req in playbackQueue) {
                playClipInternal(req)
            }
        }
        scope.launch {
            for (chunk in liveChunkQueue) {
                handleLiveChunkInternal(chunk)
            }
        }
    }

    private fun registerCallStateMonitor() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val listener = AudioManager.OnModeChangedListener { mode ->
                    updateCallStateFromMode(mode)
                }
                modeChangedListener = listener
                audioManager.addOnModeChangedListener(context.mainExecutor, listener)
            } catch (_: Exception) {
            }
        }
        refreshExternalCallState()
    }

    fun checkExternalCallActive(): Boolean {
        return refreshExternalCallState()
    }

    private fun refreshExternalCallState(): Boolean {
        val mode = try {
            audioManager.mode
        } catch (_: Exception) {
            AudioManager.MODE_NORMAL
        }
        return updateCallStateFromMode(mode)
    }

    private fun updateCallStateFromMode(mode: Int): Boolean {
        val busyInCall = mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_IN_COMMUNICATION ||
            mode == AudioManager.MODE_RINGTONE
        val prev = _isInExternalCall.value
        _isInExternalCall.value = busyInCall
        if (busyInCall && !prev) {
            logger.log(LogCategory.AUDIO, "Phone or WhatsApp call detected — RelayTalk audio muted.")
            stopPlayback()
            if (_isRecording.value) cancelRecording()
        } else if (!busyInCall && prev) {
            logger.log(LogCategory.AUDIO, "Call ended — RelayTalk live audio restored.")
        }
        return busyInCall
    }

    fun setRogerBeepEnabled(enabled: Boolean) {
        rogerBeepEnabled = enabled
    }

    fun refreshVolumeState() {
        try {
            val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            _lowVolumeWarning.value = current.toFloat() / max.toFloat() < 0.25f
        } catch (_: Exception) {
            _lowVolumeWarning.value = false
        }
    }

    fun boostVolume() {
        applyVoiceVolumePercent(85)
    }

    fun updateAudioStudioConfig(
        micGain: Float,
        noiseSuppression: Boolean,
        echoCancellation: Boolean,
        speakerphone: Boolean,
        alarmVolumePercent: Int,
        voiceVolumePercent: Int
    ) {
        this.micGain = micGain.coerceIn(0.5f, 3.0f)
        this.noiseSuppressionEnabled = noiseSuppression
        this.echoCancellationEnabled = echoCancellation
        this.speakerphoneMode = speakerphone
        this.alarmVolumePercent = alarmVolumePercent.coerceIn(20, 100)
        this.voiceVolumePercent = voiceVolumePercent.coerceIn(10, 100)
        applySpeakerRouting()
    }

    fun applyVoiceVolumePercent(percent: Int) {
        val clamped = percent.coerceIn(10, 100)
        voiceVolumePercent = clamped
        try {
            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val target = ((max * clamped) / 100f).toInt().coerceIn(1, max)
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
            refreshVolumeState()
        } catch (_: Exception) {
        }
    }

    fun applyAlarmVolumePercent(percent: Int) {
        val clamped = percent.coerceIn(20, 100)
        alarmVolumePercent = clamped
        try {
            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM).coerceAtLeast(1)
            val target = ((max * clamped) / 100f).toInt().coerceIn(1, max)
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, target, 0)
        } catch (_: Exception) {
        }
    }

    private fun applySpeakerRouting() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val targetType = if (speakerphoneMode) {
                    android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                } else {
                    android.media.AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                }
                val device = audioManager.availableCommunicationDevices.firstOrNull { it.type == targetType }
                if (device != null) audioManager.setCommunicationDevice(device)
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = speakerphoneMode
            }
        }
    }

    private fun attachAudioEffects(sessionId: Int) {
        releaseAudioEffects()
        if (noiseSuppressionEnabled) {
            runCatching {
                if (NoiseSuppressor.isAvailable()) {
                    noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
                }
            }
        }
        if (echoCancellationEnabled) {
            runCatching {
                if (AcousticEchoCanceler.isAvailable()) {
                    echoCanceler = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
                }
            }
        }
    }

    private fun releaseAudioEffects() {
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null
        runCatching { echoCanceler?.release() }
        echoCanceler = null
    }

    fun startMicTest() {
        if (_isMicTesting.value || _isRecording.value || !hasMicPermission()) return
        _isMicTesting.value = true
        micTestJob = scope.launch {
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(1024)
            var rec: AudioRecord? = null
            try {
                rec = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf
                )
                if (rec.state != AudioRecord.STATE_INITIALIZED) return@launch
                attachAudioEffects(rec.audioSessionId)
                val buf = ShortArray((minBuf / 2).coerceAtLeast(320))
                rec.startRecording()
                while (isActive && _isMicTesting.value && !_isRecording.value) {
                    val read = rec.read(buf, 0, buf.size)
                    if (read > 0) {
                        var sumSq = 0.0
                        val g = micGain
                        for (i in 0 until read) {
                            val s = applyMicGain(buf[i], g)
                            sumSq += s.toDouble() * s.toDouble()
                        }
                        val rms = sqrt(sumSq / read) / 14000.0
                        _micTestLevel.value = rms.toFloat().coerceIn(0.02f, 1f)
                    } else {
                        delay(20)
                    }
                }
            } catch (_: Exception) {
            } finally {
                releaseAudioEffects()
                runCatching { rec?.stop() }
                runCatching { rec?.release() }
                _micTestLevel.value = 0f
                _isMicTesting.value = false
            }
        }
    }

    fun stopMicTest() {
        _isMicTesting.value = false
        micTestJob?.cancel()
        micTestJob = null
        _micTestLevel.value = 0f
    }

    fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun startRecording(
        onLiveChunk: (LiveVoiceChunk) -> Unit,
        onMaxDurationReached: (RecordedVoiceClip?) -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        if (_isRecording.value) return false
        if (refreshExternalCallState()) {
            onError("Paused while you are on a phone or WhatsApp call.")
            return false
        }
        if (!hasMicPermission()) {
            onError("Microphone permission is required to talk.")
            return false
        }

        // Stop mic test or playing audio so our mic stays clean while talking
        if (_isMicTesting.value) stopMicTest()
        if (_isPlaying.value) stopPlayback()

        cancelRequested = false
        stopRequested = false
        _recordingElapsedMs.value = 0L
        _liveAmplitude.value = 0f
        _isRecording.value = true
        vibratePulse(30L)

        val streamId = UUID.randomUUID().toString()
        recordJob = scope.launch {
            if (rogerBeepEnabled) {
                playTone(freqHz = 980.0, durationMs = 45, gain = 0.20f)
            }
            val clip = recordLoop(streamId, onLiveChunk, onError)
            _isRecording.value = false
            _liveAmplitude.value = 0f
            _recordingElapsedMs.value = 0L
            if (stopRequested && !cancelRequested) {
                // Delivered by caller via stopRecordingAndCollect()
            } else if (!cancelRequested) {
                if (rogerBeepEnabled && clip != null) {
                    playTone(freqHz = 740.0, durationMs = 60, gain = 0.18f)
                }
                withContext(Dispatchers.Main) { onMaxDurationReached(clip) }
            }
        }
        return true
    }

    suspend fun stopRecordingAndCollect(): RecordedVoiceClip? {
        if (!_isRecording.value && recordJob == null) return null
        stopRequested = true
        val job = recordJob
        recordJob = null
        val captured = waitForRecorderStop(job)
        if (rogerBeepEnabled && captured != null && !cancelRequested) {
            scope.launch {
                playTone(freqHz = 780.0, durationMs = 40, gain = 0.16f)
                delay(30)
                playTone(freqHz = 1040.0, durationMs = 55, gain = 0.16f)
            }
        }
        return captured
    }

    fun cancelRecording() {
        cancelRequested = true
        stopRequested = true
        try {
            activeRecorder?.stop()
        } catch (_: Exception) {
        }
        recordJob?.cancel()
        recordJob = null
        _isRecording.value = false
        _liveAmplitude.value = 0f
        _recordingElapsedMs.value = 0L
    }

    private var lastCapturedClip: RecordedVoiceClip? = null

    private suspend fun waitForRecorderStop(job: Job?): RecordedVoiceClip? {
        return withContext(Dispatchers.IO) {
            val deadline = System.currentTimeMillis() + 1400L
            while (job != null && job.isActive && System.currentTimeMillis() < deadline) {
                delay(20)
            }
            _isRecording.value = false
            _liveAmplitude.value = 0f
            _recordingElapsedMs.value = 0L
            val result = lastCapturedClip
            lastCapturedClip = null
            result
        }
    }

    private suspend fun recordLoop(
        streamId: String,
        onLiveChunk: (LiveVoiceChunk) -> Unit,
        onError: (String) -> Unit
    ): RecordedVoiceClip? {
        lastCapturedClip = null
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(1024)

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            ).let { candidate ->
                if (candidate.state == AudioRecord.STATE_INITIALIZED) candidate
                else {
                    candidate.release()
                    AudioRecord(
                        MediaRecorder.AudioSource.MIC,
                        SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBuf * 2
                    )
                }
            }
        } catch (e: SecurityException) {
            logger.log(LogCategory.ERROR, "Mic permission denied: ${e.message}")
            onError("Microphone permission denied.")
            return null
        } catch (e: Exception) {
            logger.log(LogCategory.ERROR, "Mic unavailable: ${e.message}")
            onError("Could not start microphone on this device.")
            return null
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            logger.log(LogCategory.ERROR, "AudioRecord failed to initialize.")
            onError("Microphone is busy or unavailable.")
            return null
        }

        activeRecorder = recorder
        attachAudioEffects(recorder.audioSessionId)
        val pcmBuffer = ShortArray((minBuf / 2).coerceAtLeast(320))
        val allShorts = ArrayList<Short>(SAMPLE_RATE * 6)
        val pendingChunk = ArrayList<Short>(LIVE_CHUNK_SAMPLES + 512)
        var chunkSeq = 0
        val startMs = System.currentTimeMillis()

        try {
            recorder.startRecording()
            while (scope.isActive && !stopRequested && !cancelRequested) {
                val elapsed = System.currentTimeMillis() - startMs
                _recordingElapsedMs.value = elapsed.coerceAtMost(MAX_DURATION_MS)
                if (elapsed >= MAX_DURATION_MS) break

                val read = recorder.read(pcmBuffer, 0, pcmBuffer.size)
                if (read > 0) {
                    val g = micGain
                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val s = applyMicGain(pcmBuffer[i], g)
                        allShorts.add(s)
                        pendingChunk.add(s)
                        sumSq += s.toDouble() * s.toDouble()
                    }
                    val rms = sqrt(sumSq / read) / 14000.0
                    _liveAmplitude.value = rms.toFloat().coerceIn(0.05f, 1f)

                    // Stream live ~320 ms chunk immediately while user is still speaking!
                    while (pendingChunk.size >= LIVE_CHUNK_SAMPLES) {
                        val chunkShorts = ShortArray(LIVE_CHUNK_SAMPLES) { pendingChunk[it] }
                        pendingChunk.subList(0, LIVE_CHUNK_SAMPLES).clear()
                        val encodedChunk = ImaAdpcmCodec.encode(chunkShorts)
                        onLiveChunk(
                            LiveVoiceChunk(
                                streamId = streamId,
                                seq = chunkSeq++,
                                adpcmBytes = encodedChunk,
                                sampleRate = SAMPLE_RATE,
                                isFinal = false,
                                totalDurationMs = (allShorts.size * 1000L) / SAMPLE_RATE
                            )
                        )
                    }
                } else if (read < 0) {
                    delay(15)
                }
            }
        } catch (e: Exception) {
            logger.log(LogCategory.ERROR, "Recording interrupted: ${e.message}")
        } finally {
            try {
                recorder.stop()
            } catch (_: Exception) {
            }
            recorder.release()
            activeRecorder = null
        }

        if (cancelRequested) {
            // Still tell receivers to close cleanly if we already streamed a chunk
            if (chunkSeq > 0) {
                onLiveChunk(
                    LiveVoiceChunk(
                        streamId = streamId,
                        seq = chunkSeq,
                        adpcmBytes = ByteArray(0),
                        sampleRate = SAMPLE_RATE,
                        isFinal = true,
                        totalDurationMs = (allShorts.size * 1000L) / SAMPLE_RATE
                    )
                )
            }
            return null
        }

        if (allShorts.size < (SAMPLE_RATE * 0.2f).toInt() && chunkSeq == 0) {
            return null
        }

        // Flush remaining live tail chunk with isFinal = true so teammates hear the very last word!
        val tailShorts = if (pendingChunk.isNotEmpty()) {
            ShortArray(pendingChunk.size) { pendingChunk[it] }
        } else ShortArray(0)
        val finalEncoded = if (tailShorts.isNotEmpty()) ImaAdpcmCodec.encode(tailShorts) else ByteArray(0)
        val durationMs = ((allShorts.size * 1000L) / SAMPLE_RATE).coerceAtLeast(300L)
        onLiveChunk(
            LiveVoiceChunk(
                streamId = streamId,
                seq = chunkSeq,
                adpcmBytes = finalEncoded,
                sampleRate = SAMPLE_RATE,
                isFinal = true,
                totalDurationMs = durationMs
            )
        )

        val fullShorts = ShortArray(allShorts.size) { allShorts[it] }
        val encoded = ImaAdpcmCodec.encode(fullShorts)
        val waveform = ImaAdpcmCodec.computeWaveformBars(fullShorts, 28)

        val clip = RecordedVoiceClip(
            streamId = streamId,
            adpcmBytes = encoded,
            sampleRate = SAMPLE_RATE,
            durationMs = durationMs,
            waveform = waveform
        )
        lastCapturedClip = clip
        return clip
    }

    /**
     * Immediately plays an incoming real-time voice chunk out loud — works even when screen is off
     * or the app is in the background.
     */
    fun enqueueLiveChunk(request: LiveChunkPlaybackRequest) {
        if (refreshExternalCallState()) return
        refreshVolumeState()
        acquirePlaybackWakeLock()
        liveChunkQueue.trySend(request)
    }

    fun enqueuePlayback(request: PlaybackRequest) {
        if (refreshExternalCallState()) return
        refreshVolumeState()
        acquirePlaybackWakeLock()
        playbackQueue.trySend(request)
    }

    fun stopPlayback() {
        try {
            activeTrack?.pause()
            activeTrack?.flush()
            activeTrack?.stop()
        } catch (_: Exception) {
        }
        scope.launch {
            liveMutex.withLock {
                closeLiveTrackLocked(playEndChime = false)
            }
        }
        _isPlaying.value = false
        _isLiveReceiving.value = false
        _playingClipId.value = null
        _playingSenderName.value = null
        _playingProgress.value = 0f
        releaseAudioFocus()
        releasePlaybackWakeLock()
    }

    private suspend fun handleLiveChunkInternal(chunk: LiveChunkPlaybackRequest) {
        liveMutex.withLock {
            try {
                // Switching to a new incoming speaker? Close previous stream gracefully.
                if (liveStreamId != null && liveStreamId != chunk.streamId) {
                    closeLiveTrackLocked(playEndChime = false)
                }

                // First packet of a live stream
                if (liveStreamId == null) {
                    if (chunk.pcmSamples.isEmpty() && chunk.isFinal) return
                    liveStreamId = chunk.streamId
                    liveSenderName = chunk.senderName
                    liveFramesWritten = 0L

                    acquirePlaybackWakeLock()
                    requestAudioFocus()
                    _isPlaying.value = true
                    _isLiveReceiving.value = true
                    _playingClipId.value = chunk.streamId
                    _playingSenderName.value = chunk.senderName
                    _playingProgress.value = 0.5f

                    if (rogerBeepEnabled) {
                        vibratePulse(35L)
                        playTone(freqHz = 660.0, durationMs = 35, gain = 0.16f)
                        delay(20)
                        playTone(freqHz = 880.0, durationMs = 45, gain = 0.16f)
                    }

                    val sr = chunk.sampleRate.coerceIn(4000, 16000)
                    val minBuf = AudioTrack.getMinBufferSize(
                        sr,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT
                    ).coerceAtLeast(1024)

                    liveTrack = AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(sr)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build()
                        )
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .setBufferSizeInBytes(minBuf * 3)
                        .build()
                        .also { it.play() }
                }

                val track = liveTrack
                if (track != null && chunk.pcmSamples.isNotEmpty()) {
                    var offset = 0
                    while (offset < chunk.pcmSamples.size && scope.isActive) {
                        val written = track.write(
                            chunk.pcmSamples,
                            offset,
                            chunk.pcmSamples.size - offset,
                            AudioTrack.WRITE_BLOCKING
                        )
                        if (written <= 0) break
                        offset += written
                        liveFramesWritten += written.toLong()
                    }
                }

                // Reset idle timeout watchdog in case final packet drops over weak radio
                liveIdleCloseJob?.cancel()
                if (chunk.isFinal) {
                    drainTrackBuffer(liveTrack, liveFramesWritten, chunk.sampleRate)
                    closeLiveTrackLocked(playEndChime = rogerBeepEnabled)
                } else {
                    liveIdleCloseJob = scope.launch {
                        delay(2_400L)
                        liveMutex.withLock {
                            if (liveStreamId == chunk.streamId) {
                                drainTrackBuffer(liveTrack, liveFramesWritten, chunk.sampleRate)
                                closeLiveTrackLocked(playEndChime = false)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                logger.log(LogCategory.ERROR, "Live playback error: ${e.message}")
                closeLiveTrackLocked(playEndChime = false)
            }
        }
    }

    private fun closeLiveTrackLocked(playEndChime: Boolean) {
        liveIdleCloseJob?.cancel()
        liveIdleCloseJob = null
        val track = liveTrack
        liveTrack = null
        liveStreamId = null
        liveSenderName = null
        liveFramesWritten = 0L

        if (track != null) {
            try {
                track.stop()
                track.release()
            } catch (_: Exception) {
            }
            if (playEndChime) {
                playTone(freqHz = 740.0, durationMs = 40, gain = 0.14f)
            }
        }
        _isLiveReceiving.value = false
        if (activeTrack == null) {
            _isPlaying.value = false
            _playingClipId.value = null
            _playingSenderName.value = null
            _playingProgress.value = 0f
            releaseAudioFocus()
            releasePlaybackWakeLock()
        }
    }

    private suspend fun playClipInternal(request: PlaybackRequest) {
        withContext(Dispatchers.IO) {
            try {
                val pcm = ImaAdpcmCodec.decode(request.adpcmBytes)
                if (pcm.isEmpty()) return@withContext

                acquirePlaybackWakeLock()
                requestAudioFocus()
                _isPlaying.value = true
                _isLiveReceiving.value = false
                _playingClipId.value = request.clipId
                _playingSenderName.value = request.senderName
                _playingProgress.value = 0f

                if (request.playIncomingChime && rogerBeepEnabled) {
                    vibratePulse(35L)
                    playTone(freqHz = 660.0, durationMs = 45, gain = 0.16f)
                    delay(25)
                    playTone(freqHz = 880.0, durationMs = 55, gain = 0.16f)
                }

                val sampleRate = request.sampleRate.coerceIn(4000, 16000)
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(1024)

                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(minBuf * 2)
                    .build()

                activeTrack = track
                track.play()

                val chunkSize = 800
                var offset = 0
                while (offset < pcm.size && scope.isActive && activeTrack != null) {
                    val count = (pcm.size - offset).coerceAtMost(chunkSize)
                    val written = track.write(pcm, offset, count, AudioTrack.WRITE_BLOCKING)
                    if (written <= 0) break
                    offset += written
                    _playingProgress.value = offset.toFloat() / pcm.size.toFloat()
                }

                // Wait for the AudioTrack to fully drain all written samples so the ending never cuts off!
                if (activeTrack != null) {
                    drainTrackBuffer(track, offset.toLong(), sampleRate)
                }
                track.stop()
                track.release()
            } catch (e: Exception) {
                logger.log(LogCategory.ERROR, "Playback error: ${e.message}")
            } finally {
                activeTrack = null
                if (!_isLiveReceiving.value) {
                    _isPlaying.value = false
                    _playingClipId.value = null
                    _playingSenderName.value = null
                    _playingProgress.value = 0f
                    releaseAudioFocus()
                    releasePlaybackWakeLock()
                }
            }
        }
    }

    private suspend fun drainTrackBuffer(track: AudioTrack?, totalFrames: Long, sampleRate: Int) {
        if (track == null || totalFrames <= 0L) return
        val maxWaitMs = ((totalFrames * 1000L) / sampleRate.coerceAtLeast(4000)).coerceIn(180L, 1200L) + 180L
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (scope.isActive && System.currentTimeMillis() < deadline) {
            val head = try {
                track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
            } catch (_: Exception) {
                break
            }
            if (head >= totalFrames - 64L) break
            delay(25)
        }
        delay(60)
    }

    private fun requestAudioFocus() {
        if (audioFocusHeld) return
        try {
            val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS ||
                    change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                ) {
                    // Another call or VoIP app took audio focus — mute cleanly immediately
                    stopPlayback()
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAcceptsDelayedFocusGain(false)
                    .setOnAudioFocusChangeListener(focusListener)
                    .build()
                audioFocusRequest = req
                audioFocusHeld = audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            } else {
                @Suppress("DEPRECATION")
                val res = audioManager.requestAudioFocus(
                    focusListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                )
                audioFocusHeld = res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseAudioFocus() {
        if (!audioFocusHeld) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(null)
            }
        } catch (_: Exception) {
        }
        audioFocusHeld = false
    }

    private fun acquirePlaybackWakeLock() {
        try {
            if (playbackWakeLock == null) {
                playbackWakeLock = powerManager?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "RelayTalk::VoicePlaybackWakeLock"
                )?.apply {
                    setReferenceCounted(false)
                }
            }
            playbackWakeLock?.acquire(25_000L)
        } catch (_: Exception) {
        }
    }

    private fun releasePlaybackWakeLock() {
        try {
            if (playbackWakeLock?.isHeld == true) playbackWakeLock?.release()
        } catch (_: Exception) {
        }
    }

    private fun playTone(freqHz: Double, durationMs: Int, gain: Float) {
        try {
            val sr = 16000
            val count = (sr * durationMs) / 1000
            val samples = ShortArray(count)
            val fadeSamples = (count / 6).coerceAtLeast(1)
            for (i in 0 until count) {
                val env = when {
                    i < fadeSamples -> i.toFloat() / fadeSamples
                    i > count - fadeSamples -> (count - i).toFloat() / fadeSamples
                    else -> 1f
                }
                val wave = sin(2.0 * PI * freqHz * i / sr)
                samples[i] = (wave * gain * env * Short.MAX_VALUE).toInt().toShort()
            }
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sr)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(samples.size * 2)
                .build()
            track.write(samples, 0, samples.size)
            track.play()
            Thread.sleep(durationMs.toLong() + 18L)
            track.stop()
            track.release()
        } catch (_: Exception) {
            // Safe ignore if audio device is unavailable
        }
    }

    private fun vibratePulse(ms: Long) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.vibrate(
                    VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    v?.vibrate(ms)
                }
            }
        } catch (_: Exception) {
        }
    }

    fun playMessageAlertChime() {
        if (refreshExternalCallState()) return
        scope.launch {
            acquirePlaybackWakeLock()
            vibratePulse(45L)
            playTone(freqHz = 784.0, durationMs = 55, gain = 0.14f)
            delay(25)
            playTone(freqHz = 1046.0, durationMs = 70, gain = 0.14f)
            if (!_isPlaying.value) releasePlaybackWakeLock()
        }
    }

    fun playIncomingRingTone() {
        if (refreshExternalCallState()) return
        scope.launch {
            acquirePlaybackWakeLock()
            requestAudioFocus()
            vibratePulse(140L)
            playTone(freqHz = 880.0, durationMs = 110, gain = 0.24f)
            delay(70)
            playTone(freqHz = 1175.0, durationMs = 130, gain = 0.24f)
            delay(180)
            playTone(freqHz = 880.0, durationMs = 110, gain = 0.20f)
            delay(70)
            playTone(freqHz = 1175.0, durationMs = 130, gain = 0.20f)
            if (!_isPlaying.value) {
                releaseAudioFocus()
                releasePlaybackWakeLock()
            }
        }
    }

    fun playChannelBusyTone() {
        if (refreshExternalCallState()) return
        scope.launch {
            vibratePulse(65L)
            playTone(freqHz = 360.0, durationMs = 75, gain = 0.18f)
            delay(35)
            playTone(freqHz = 290.0, durationMs = 95, gain = 0.18f)
        }
    }

    fun startUrgentAlarmSiren() {
        if (_isAlarmRinging.value) return
        _isAlarmRinging.value = true
        alarmSirenJob?.cancel()
        alarmSirenJob = scope.launch {
            acquirePlaybackWakeLock()
            applyAlarmVolumePercent(alarmVolumePercent)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val speaker = audioManager.availableCommunicationDevices.firstOrNull {
                        it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                    }
                    if (speaker != null) audioManager.setCommunicationDevice(speaker)
                } else {
                    @Suppress("DEPRECATION")
                    audioManager.isSpeakerphoneOn = true
                }
            }
            val startMs = System.currentTimeMillis()
            // Repeating Foodpanda-style urgent dual-tone siren on STREAM_ALARM (bypasses silent ringer!)
            while (isActive && _isAlarmRinging.value && (System.currentTimeMillis() - startMs) < 45_000L) {
                vibratePulse(320L)
                playAlarmTone(freqHz = 960.0, durationMs = 200, gain = 0.90f)
                if (!_isAlarmRinging.value) break
                playAlarmTone(freqHz = 1320.0, durationMs = 240, gain = 0.92f)
                delay(110)
                if (!_isAlarmRinging.value) break
                playAlarmTone(freqHz = 960.0, durationMs = 200, gain = 0.90f)
                playAlarmTone(freqHz = 1320.0, durationMs = 260, gain = 0.95f)
                delay(420)
            }
            _isAlarmRinging.value = false
            applySpeakerRouting()
            if (!_isPlaying.value) releasePlaybackWakeLock()
        }
    }

    fun stopUrgentAlarmSiren() {
        _isAlarmRinging.value = false
        alarmSirenJob?.cancel()
        alarmSirenJob = null
        applySpeakerRouting()
        if (!_isPlaying.value) releasePlaybackWakeLock()
    }

    private fun playAlarmTone(freqHz: Double, durationMs: Int, gain: Float) {
        try {
            val sr = 16000
            val count = (sr * durationMs) / 1000
            val samples = ShortArray(count)
            val fadeSamples = (count / 10).coerceAtLeast(1)
            for (i in 0 until count) {
                val env = when {
                    i < fadeSamples -> i.toFloat() / fadeSamples
                    i > count - fadeSamples -> (count - i).toFloat() / fadeSamples
                    else -> 1f
                }
                // Bright harmonic mix cuts through noisy streets/warehouses cleanly
                val base = sin(2.0 * PI * freqHz * i / sr)
                val overtone = 0.35 * sin(2.0 * PI * freqHz * 2.0 * i / sr)
                val mixed = ((base + overtone) / 1.35 * gain * env).coerceIn(-1.0, 1.0)
                samples[i] = (mixed * Short.MAX_VALUE).toInt().toShort()
            }
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sr)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(samples.size * 2)
                .build()
            track.write(samples, 0, samples.size)
            track.play()
            Thread.sleep(durationMs.toLong() + 18L)
            track.stop()
            track.release()
        } catch (_: Exception) {
        }
    }

    fun release() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (modeChangedListener as? AudioManager.OnModeChangedListener)?.let {
                try {
                    audioManager.removeOnModeChangedListener(it)
                } catch (_: Exception) {
                }
            }
            modeChangedListener = null
        }
        stopUrgentAlarmSiren()
        stopMicTest()
        releaseAudioEffects()
        cancelRecording()
        stopPlayback()
        playbackQueue.close()
        liveChunkQueue.close()
    }

    companion object {
        const val SAMPLE_RATE = 8000
        const val MAX_DURATION_MS = 15_000L
        // ~320 ms per live voice chunk (1,280 bytes ADPCM -> ultra-fast over Bluetooth & MQTT!)
        const val LIVE_CHUNK_SAMPLES = 2560

        /**
         * Software microphone gain with smooth tanh soft-clipping limiter so loud shouts
         * never harshly distort while quiet microphones get boosted clearly.
         */
        fun applyMicGain(sample: Short, gain: Float): Short {
            val scaled = (sample / 32768.0) * gain.coerceIn(0.5f, 3.0f)
            val limited = kotlin.math.tanh(scaled)
            return (limited * 32767.0).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }
}
