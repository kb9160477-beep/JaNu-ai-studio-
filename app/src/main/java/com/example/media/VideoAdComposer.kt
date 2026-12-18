package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Log
import com.example.model.VideoAdPlan
import com.example.model.VideoScenePlan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.sin

private const val TAG = "VideoAdComposer"
private const val VIDEO_WIDTH = 720
private const val VIDEO_HEIGHT = 1280
private const val FPS = 24
private const val SAMPLE_RATE = 44100

class VideoAdComposer(private val context: Context) {

    suspend fun composeMp4(
        plan: VideoAdPlan,
        sceneBitmaps: List<Bitmap>,
        outputFile: File,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.Default) {
        runCatching {
            require(plan.scenes.isNotEmpty()) { "Video plan must contain at least one scene." }
            require(sceneBitmaps.isNotEmpty()) { "At least one scene image is required." }

            onProgress(0.05f)
            val totalSeconds = plan.scenes.sumOf { it.durationSeconds.coerceIn(3, 5) }
            val totalFrames = totalSeconds * FPS
            val totalAudioSamples = totalSeconds * SAMPLE_RATE

            // 1. Synthesize Urdu or English TTS voiceover clips per scene
            val sceneAudioTracks = synthesizeSceneVoiceovers(plan)
            onProgress(0.25f)

            // 2. Mix voiceover PCM with warm ambient gold-studio synth chord progression
            val mixedPcm = buildMixedAudioTrack(
                plan = plan,
                sceneClips = sceneAudioTracks,
                totalSamples = totalAudioSamples
            )
            onProgress(0.35f)

            // 3. Encode H.264 Video + AAC Audio into MP4 container via MediaCodec + MediaMuxer
            encodeToMp4(
                plan = plan,
                sceneBitmaps = sceneBitmaps,
                pcmSamples = mixedPcm,
                totalFrames = totalFrames,
                outputFile = outputFile,
                onEncodeProgress = { ratio ->
                    onProgress(0.35f + ratio * 0.65f)
                }
            )
            outputFile
        }
    }

    private suspend fun synthesizeSceneVoiceovers(plan: VideoAdPlan): List<ShortArray> {
        val targetLocale = if (plan.languageCode == "ur") {
            Locale.forLanguageTag("ur-PK")
        } else {
            Locale.US
        }
        val ttsReady = withTimeoutOrNull(4_000L) {
            initTts(targetLocale)
        } ?: return emptyList()

        return try {
            val clips = mutableListOf<ShortArray>()
            val tempDir = File(context.cacheDir, "tts_clips").apply { mkdirs() }
            plan.scenes.forEachIndexed { idx, scene ->
                val wavFile = File(tempDir, "scene_${idx}_${System.currentTimeMillis()}.wav")
                val ok = withTimeoutOrNull(8_000L) {
                    synthesizeTextToWav(ttsReady, scene.voiceoverLine, wavFile, "scene_$idx")
                } ?: false
                if (ok && wavFile.exists() && wavFile.length() > 44) {
                    clips.add(readWavPcmResampled(wavFile, SAMPLE_RATE))
                } else {
                    clips.add(ShortArray(0))
                }
                wavFile.delete()
            }
            clips
        } finally {
            ttsReady.stop()
            ttsReady.shutdown()
        }
    }

    private suspend fun initTts(locale: Locale): TextToSpeech? =
        suspendCancellableCoroutine { cont ->
            var ttsRef: TextToSpeech? = null
            ttsRef = TextToSpeech(context.applicationContext) { status ->
                if (!cont.isActive) return@TextToSpeech
                if (status == TextToSpeech.SUCCESS) {
                    val engine = ttsRef
                    val langResult = engine?.setLanguage(locale) ?: TextToSpeech.LANG_NOT_SUPPORTED
                    if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                        if (locale.language == "ur") {
                            engine?.setLanguage(Locale.forLanguageTag("ur"))
                        } else {
                            engine?.setLanguage(Locale.US)
                        }
                    }
                    cont.resume(engine)
                } else {
                    cont.resume(null)
                }
            }
            cont.invokeOnCancellation {
                runCatching { ttsRef.shutdown() }
            }
        }

    private suspend fun synthesizeTextToWav(
        tts: TextToSpeech,
        text: String,
        outFile: File,
        utteranceId: String
    ): Boolean = suspendCancellableCoroutine { cont ->
        if (text.isBlank()) {
            cont.resume(false)
            return@suspendCancellableCoroutine
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) {
                if (id == utteranceId && cont.isActive) cont.resume(true)
            }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) {
                if (id == utteranceId && cont.isActive) cont.resume(false)
            }
            override fun onError(id: String?, errorCode: Int) {
                if (id == utteranceId && cont.isActive) cont.resume(false)
            }
        })
        val params = Bundle()
        val result = tts.synthesizeToFile(text, params, outFile, utteranceId)
        if (result != TextToSpeech.SUCCESS && cont.isActive) {
            cont.resume(false)
        }
    }

    private fun readWavPcmResampled(wavFile: File, targetRate: Int): ShortArray {
        return try {
            RandomAccessFile(wavFile, "r").use { raf ->
                val header = ByteArray(44)
                raf.readFully(header)
                val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
                val channels = bb.getShort(22).toInt().coerceAtLeast(1)
                val srcRate = bb.getInt(24).coerceAtLeast(8000)
                val bitsPerSample = bb.getShort(34).toInt().coerceAtLeast(16)
                val dataBytesLen = (raf.length() - 44).toInt().coerceAtLeast(0)
                val raw = ByteArray(dataBytesLen)
                raf.readFully(raw)

                val sampleBytes = (bitsPerSample / 8).coerceAtLeast(2)
                val frameCount = dataBytesLen / (channels * sampleBytes)
                val mono = ShortArray(frameCount)
                val sampleBuf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until frameCount) {
                    val sample = sampleBuf.getShort(i * channels * sampleBytes)
                    mono[i] = sample
                }
                if (srcRate == targetRate || mono.isEmpty()) {
                    mono
                } else {
                    val outLen = ((mono.size.toLong() * targetRate) / srcRate).toInt().coerceAtLeast(1)
                    ShortArray(outLen) { outIdx ->
                        val srcPos = (outIdx.toDouble() * srcRate) / targetRate
                        val i0 = srcPos.toInt().coerceIn(0, mono.lastIndex)
                        val i1 = (i0 + 1).coerceIn(0, mono.lastIndex)
                        val frac = srcPos - i0
                        ((mono[i0] * (1.0 - frac)) + (mono[i1] * frac)).toInt().toShort()
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not decode WAV clip; continuing with music bed", e)
            ShortArray(0)
        }
    }

    private fun buildMixedAudioTrack(
        plan: VideoAdPlan,
        sceneClips: List<ShortArray>,
        totalSamples: Int
    ): ShortArray {
        val output = ShortArray(totalSamples)
        // Warm studio ambient pad (A minor / F major / C major / G major chord cycle)
        val chordFreqs = arrayOf(
            doubleArrayOf(220.0, 261.63, 329.63),
            doubleArrayOf(174.61, 220.0, 261.63),
            doubleArrayOf(196.0, 246.94, 293.66)
        )

        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE
            val chordIdx = ((t / 3.5).toInt()) % chordFreqs.size
            val freqs = chordFreqs[chordIdx]
            val env = (0.5 + 0.5 * sin(2.0 * PI * 0.35 * t)).coerceIn(0.2, 1.0)
            var sum = 0.0
            for (f in freqs) {
                sum += sin(2.0 * PI * f * t)
            }
            val musicSample = (sum / freqs.size) * 3200.0 * env
            output[i] = musicSample.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }

        // Overlay voiceover clips aligned to each scene start
        var sampleCursor = (SAMPLE_RATE * 0.25).toInt()
        plan.scenes.forEachIndexed { idx, scene ->
            val sceneSamples = scene.durationSeconds * SAMPLE_RATE
            val clip = sceneClips.getOrNull(idx)
            if (clip != null && clip.isNotEmpty()) {
                val maxCopy = minOf(clip.size, totalSamples - sampleCursor)
                for (j in 0 until maxCopy) {
                    val destIdx = sampleCursor + j
                    // Duck background music while speaking
                    val duckedMusic = (output[destIdx] * 0.35).toInt()
                    val mixed = duckedMusic + (clip[j] * 0.92).toInt()
                    output[destIdx] = mixed.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
            }
            sampleCursor += sceneSamples
        }
        return output
    }

    private fun encodeToMp4(
        plan: VideoAdPlan,
        sceneBitmaps: List<Bitmap>,
        pcmSamples: ShortArray,
        totalFrames: Int,
        outputFile: File,
        onEncodeProgress: (Float) -> Unit
    ) {
        val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, VIDEO_WIDTH, VIDEO_HEIGHT).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 2_400_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val audioFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }

        val videoEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val audioEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        var videoTrackIndex = -1
        var audioTrackIndex = -1
        var muxerStarted = false

        try {
            videoEncoder.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = videoEncoder.createInputSurface()
            videoEncoder.start()

            audioEncoder.configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            audioEncoder.start()

            val videoBufferInfo = MediaCodec.BufferInfo()
            val audioBufferInfo = MediaCodec.BufferInfo()

            // Precompute scene frame ranges
            val sceneRanges = mutableListOf<Triple<Int, Int, VideoScenePlan>>()
            var frameAcc = 0
            plan.scenes.forEach { scene ->
                val count = scene.durationSeconds * FPS
                sceneRanges.add(Triple(frameAcc, frameAcc + count, scene))
                frameAcc += count
            }

            // Encode all video frames via Canvas -> inputSurface
            var currentFrame = 0
            var audioSampleCursor = 0
            var videoEosSent = false
            var audioEosSent = false
            var videoDone = false
            var audioDone = false

            while (!videoDone || !audioDone) {
                // 1. Feed one video frame per loop iteration if remaining
                if (currentFrame < totalFrames) {
                    val rangeIdx = sceneRanges.indexOfFirst { currentFrame in it.first until it.second }
                        .coerceAtLeast(0)
                    val (startF, endF, scene) = sceneRanges[rangeIdx]
                    val localProgress = ((currentFrame - startF).toFloat() / (endF - startF).coerceAtLeast(1)).coerceIn(0f, 1f)
                    val bitmap = sceneBitmaps[rangeIdx % sceneBitmaps.size]
                    val nextBitmap = sceneBitmaps[(rangeIdx + 1) % sceneBitmaps.size]

                    val canvas = inputSurface.lockCanvas(null)
                    try {
                        drawVideoSceneFrame(
                            canvas = canvas,
                            bitmap = bitmap,
                            nextBitmap = nextBitmap,
                            businessName = plan.businessName,
                            scene = scene,
                            sceneProgress = localProgress,
                            globalProgress = currentFrame.toFloat() / totalFrames.coerceAtLeast(1)
                        )
                    } finally {
                        inputSurface.unlockCanvasAndPost(canvas)
                    }
                    currentFrame++
                    onEncodeProgress((currentFrame.toFloat() / totalFrames.coerceAtLeast(1)).coerceIn(0f, 0.95f))
                } else if (!videoEosSent) {
                    videoEncoder.signalEndOfInputStream()
                    videoEosSent = true
                }

                // 2. Feed audio PCM chunks
                if (!audioEosSent) {
                    val inputIndex = audioEncoder.dequeueInputBuffer(2_000L)
                    if (inputIndex >= 0) {
                        val inputBuf = audioEncoder.getInputBuffer(inputIndex)!!
                        inputBuf.clear()
                        if (audioSampleCursor < pcmSamples.size) {
                            val maxShorts = inputBuf.remaining() / 2
                            val count = minOf(maxShorts, pcmSamples.size - audioSampleCursor)
                            val byteOrderBuf = inputBuf.order(ByteOrder.LITTLE_ENDIAN)
                            for (s in 0 until count) {
                                byteOrderBuf.putShort(pcmSamples[audioSampleCursor + s])
                            }
                            val ptsUs = (audioSampleCursor.toLong() * 1_000_000L) / SAMPLE_RATE
                            audioEncoder.queueInputBuffer(inputIndex, 0, count * 2, ptsUs, 0)
                            audioSampleCursor += count
                        } else {
                            val ptsUs = (audioSampleCursor.toLong() * 1_000_000L) / SAMPLE_RATE
                            audioEncoder.queueInputBuffer(inputIndex, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            audioEosSent = true
                        }
                    }
                }

                // 3. Drain video encoder
                if (!videoDone) {
                    var outIndex = videoEncoder.dequeueOutputBuffer(videoBufferInfo, 2_000L)
                    while (outIndex != MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            videoTrackIndex = muxer.addTrack(videoEncoder.outputFormat)
                            if (videoTrackIndex >= 0 && audioTrackIndex >= 0 && !muxerStarted) {
                                muxer.start()
                                muxerStarted = true
                            }
                        } else if (outIndex >= 0) {
                            val encoded = videoEncoder.getOutputBuffer(outIndex)!!
                            if (videoBufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                                videoBufferInfo.size = 0
                            }
                            if (videoBufferInfo.size > 0 && muxerStarted) {
                                encoded.position(videoBufferInfo.offset)
                                encoded.limit(videoBufferInfo.offset + videoBufferInfo.size)
                                // Compute deterministic frame PTS from presentation or frame rate
                                muxer.writeSampleData(videoTrackIndex, encoded, videoBufferInfo)
                            }
                            videoEncoder.releaseOutputBuffer(outIndex, false)
                            if (videoBufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                videoDone = true
                                break
                            }
                        }
                        if (!muxerStarted && audioTrackIndex < 0) break
                        outIndex = videoEncoder.dequeueOutputBuffer(videoBufferInfo, 0L)
                    }
                }

                // 4. Drain audio encoder
                if (!audioDone) {
                    var outIndex = audioEncoder.dequeueOutputBuffer(audioBufferInfo, 2_000L)
                    while (outIndex != MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            audioTrackIndex = muxer.addTrack(audioEncoder.outputFormat)
                            if (videoTrackIndex >= 0 && audioTrackIndex >= 0 && !muxerStarted) {
                                muxer.start()
                                muxerStarted = true
                            }
                        } else if (outIndex >= 0) {
                            val encoded = audioEncoder.getOutputBuffer(outIndex)!!
                            if (audioBufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                                audioBufferInfo.size = 0
                            }
                            if (audioBufferInfo.size > 0 && muxerStarted) {
                                encoded.position(audioBufferInfo.offset)
                                encoded.limit(audioBufferInfo.offset + audioBufferInfo.size)
                                muxer.writeSampleData(audioTrackIndex, encoded, audioBufferInfo)
                            }
                            audioEncoder.releaseOutputBuffer(outIndex, false)
                            if (audioBufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                audioDone = true
                                break
                            }
                        }
                        if (!muxerStarted && videoTrackIndex < 0) break
                        outIndex = audioEncoder.dequeueOutputBuffer(audioBufferInfo, 0L)
                    }
                }
            }
            onEncodeProgress(1f)
        } finally {
            runCatching { videoEncoder.stop() }
            runCatching { videoEncoder.release() }
            runCatching { audioEncoder.stop() }
            runCatching { audioEncoder.release() }
            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            runCatching { muxer.release() }
        }
    }

    private fun drawVideoSceneFrame(
        canvas: Canvas,
        bitmap: Bitmap,
        nextBitmap: Bitmap,
        businessName: String,
        scene: VideoScenePlan,
        sceneProgress: Float,
        globalProgress: Float
    ) {
        val w = canvas.width.toFloat()
        val h = canvas.height.toFloat()
        canvas.drawColor(Color.rgb(11, 11, 15))

        // Ken Burns smooth zoom
        val zoom = 1.0f + 0.08f * sceneProgress
        val baseScale = maxOf(w / bitmap.width.toFloat(), h / bitmap.height.toFloat()) * zoom
        val drawW = bitmap.width * baseScale
        val drawH = bitmap.height * baseScale
        val left = (w - drawW) / 2f
        val top = (h - drawH) / 2f
        val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(bitmap, null, RectF(left, top, left + drawW, top + drawH), imgPaint)

        // Crossfade into next scene in final 18% of scene
        if (sceneProgress > 0.82f) {
            val alpha = (((sceneProgress - 0.82f) / 0.18f) * 255).toInt().coerceIn(0, 255)
            val nextScale = maxOf(w / nextBitmap.width.toFloat(), h / nextBitmap.height.toFloat())
            val nW = nextBitmap.width * nextScale
            val nH = nextBitmap.height * nextScale
            val fadePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                this.alpha = alpha
            }
            canvas.drawBitmap(nextBitmap, null, RectF((w - nW) / 2f, (h - nH) / 2f, (w + nW) / 2f, (h + nH) / 2f), fadePaint)
        }

        // Top & bottom luxury obsidian gradients
        val topScrim = Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, h * 0.28f, Color.argb(200, 10, 10, 15), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, w, h * 0.28f, topScrim)

        val bottomScrim = Paint().apply {
            shader = LinearGradient(0f, h * 0.56f, 0f, h, Color.TRANSPARENT, Color.argb(235, 10, 10, 15), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, h * 0.56f, w, h, bottomScrim)

        // Top brand pill
        if (businessName.isNotBlank()) {
            val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(229, 185, 76)
                textSize = 28f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val pillW = (brandPaint.measureText(businessName.uppercase()) + 56f).coerceAtMost(w * 0.8f)
            val pillLeft = (w - pillW) / 2f
            val pillRect = RectF(pillLeft, 58f, pillLeft + pillW, 114f)
            val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(215, 18, 18, 26)
            }
            val pillStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = Color.rgb(229, 185, 76)
                strokeWidth = 2.5f
            }
            canvas.drawRoundRect(pillRect, 28f, 28f, pillBg)
            canvas.drawRoundRect(pillRect, 28f, 28f, pillStroke)
            val textX = w / 2f - brandPaint.measureText(businessName.uppercase()) / 2f
            canvas.drawText(businessName.uppercase(), textX, 95f, brandPaint)
        }

        // Animated headline & subtitle at bottom
        val textAlpha = (sceneProgress * 4f).coerceIn(0f, 1f)
        val alphaInt = (textAlpha * 255).toInt()
        val slideOffset = (1f - textAlpha) * 28f

        val marginX = 56f
        val contentW = (w - marginX * 2).toInt()

        val headPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alphaInt, 245, 241, 232)
            textSize = 48f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val headLayout = StaticLayout.Builder.obtain(
            scene.headline, 0, scene.headline.length, headPaint, contentW
        ).setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(2).build()

        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alphaInt, 245, 215, 127)
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        val subLayout = StaticLayout.Builder.obtain(
            scene.subtitle, 0, scene.subtitle.length, subPaint, contentW
        ).setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(2).build()

        val totalTextH = headLayout.height + 16f + subLayout.height
        val startY = h - 110f - totalTextH + slideOffset

        canvas.save()
        canvas.translate(marginX, startY)
        headLayout.draw(canvas)
        canvas.restore()

        canvas.save()
        canvas.translate(marginX, startY + headLayout.height + 16f)
        subLayout.draw(canvas)
        canvas.restore()

        // Bottom gold progress bar
        val barBg = Paint().apply { color = Color.argb(90, 255, 255, 255) }
        val barFill = Paint().apply { color = Color.rgb(229, 185, 76) }
        canvas.drawRect(0f, h - 10f, w, h, barBg)
        canvas.drawRect(0f, h - 10f, w * globalProgress, h, barFill)
    }
}
