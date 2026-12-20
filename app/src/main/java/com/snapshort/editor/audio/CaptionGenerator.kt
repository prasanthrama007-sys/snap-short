package com.snapshort.editor.audio

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.math.abs

/** A recognised phrase, with times relative to the start of the audio that was passed in. */
data class CaptionSegment(val startMs: Long, val endMs: Long, val text: String)

class CaptionException(message: String) : Exception(message)

/**
 * Generates captions on the device with Android's speech recognizer (Android 13+), by streaming
 * the clip's own audio to it in short phrases split at pauses.
 */
class CaptionGenerator(private val context: Context) {

    val isSupported: Boolean
        get() = Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isRecognitionAvailable(context)

    suspend fun transcribe(
        audio: PcmAudio,
        languageTag: String,
        onProgress: (Int) -> Unit,
    ): List<CaptionSegment> {
        if (Build.VERSION.SDK_INT < 33) throw CaptionException("Auto-captions need Android 13 or newer.")
        val chunks = splitAtPauses(audio)
        val results = mutableListOf<CaptionSegment>()
        var languageProblem = false
        chunks.forEachIndexed { index, (start, end) ->
            onProgress(index * 100 / chunks.size.coerceAtLeast(1))
            if (isSilent(audio, start, end)) return@forEachIndexed
            val slice = audio.samples.copyOfRange(start, end)
            when (val r = recognize(slice, audio.sampleRate, languageTag)) {
                is RecognitionResult.Text -> if (r.text.isNotBlank()) {
                    results += splitIntoLines(
                        start * 1000L / audio.sampleRate,
                        end * 1000L / audio.sampleRate,
                        r.text,
                    )
                }
                is RecognitionResult.LanguageMissing -> languageProblem = true
                is RecognitionResult.NoMatch -> Unit
                is RecognitionResult.Failed -> if (results.isEmpty() && index > 2) throw CaptionException(r.message)
            }
        }
        onProgress(100)
        if (results.isEmpty() && languageProblem) {
            throw CaptionException(
                "The speech model for this language isn't on your phone yet. Android has been asked to " +
                    "download it; try again in a few minutes.",
            )
        }
        return results
    }

    private sealed interface RecognitionResult {
        data class Text(val text: String) : RecognitionResult
        data object NoMatch : RecognitionResult
        data object LanguageMissing : RecognitionResult
        data class Failed(val message: String) : RecognitionResult
    }

    private suspend fun recognize(samples: ShortArray, rate: Int, languageTag: String): RecognitionResult {
        val pipe = ParcelFileDescriptor.createPipe()
        val readSide = pipe[0]
        val writeSide = pipe[1]
        val bytes = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN).apply {
            asShortBuffer().put(samples)
        }.array()

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readSide)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, rate)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }

        // Feed the audio on a background thread; closing the pipe marks the end of speech.
        val writer = Thread {
            runCatching {
                FileOutputStream(writeSide.fileDescriptor).use { it.write(bytes) }
            }
            runCatching { writeSide.close() }
        }

        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val recognizer = if (Build.VERSION.SDK_INT >= 33 &&
                    SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
                ) {
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                } else {
                    SpeechRecognizer.createSpeechRecognizer(context)
                }
                fun finish(result: RecognitionResult) {
                    if (!cont.isActive) return
                    runCatching { recognizer.destroy() }
                    runCatching { readSide.close() }
                    cont.resume(result)
                }
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}

                    override fun onResults(results: Bundle?) {
                        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        finish(if (text.isNullOrBlank()) RecognitionResult.NoMatch else RecognitionResult.Text(text))
                    }

                    override fun onError(error: Int) {
                        when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                                finish(RecognitionResult.NoMatch)
                            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                            SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> {
                                if (Build.VERSION.SDK_INT >= 33) runCatching { recognizer.triggerModelDownload(intent) }
                                finish(RecognitionResult.LanguageMissing)
                            }
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                                finish(RecognitionResult.Failed("Speech recognition permission is missing."))
                            else -> finish(RecognitionResult.Failed("Speech recognizer error $error"))
                        }
                    }
                })
                cont.invokeOnCancellation { runCatching { recognizer.destroy() } }
                recognizer.startListening(intent)
                writer.start()
            }
        }
    }

    /** Splits audio into 1.5–4 s pieces, cutting at the quietest moment in each window. */
    private fun splitAtPauses(audio: PcmAudio): List<Pair<Int, Int>> {
        val rate = audio.sampleRate
        val total = audio.samples.size
        val minLen = (rate * 1.5).toInt()
        val maxLen = rate * 4
        val frame = rate / 20 // 50 ms
        val chunks = mutableListOf<Pair<Int, Int>>()
        var start = 0
        while (start < total) {
            if (total - start <= maxLen) {
                chunks += start to total
                break
            }
            var bestCut = start + maxLen
            var bestEnergy = Long.MAX_VALUE
            var pos = start + minLen
            while (pos + frame <= start + maxLen) {
                var e = 0L
                for (i in pos until pos + frame) e += abs(audio.samples[i].toInt())
                if (e < bestEnergy) {
                    bestEnergy = e
                    bestCut = pos + frame / 2
                }
                pos += frame
            }
            chunks += start to bestCut
            start = bestCut
        }
        return chunks
    }

    private fun isSilent(audio: PcmAudio, start: Int, end: Int): Boolean {
        if (end <= start) return true
        var sum = 0L
        for (i in start until end) sum += abs(audio.samples[i].toInt())
        return sum / (end - start) < 120
    }

    /** Breaks a phrase into short caption lines (max 4 words) spread over its time span. */
    private fun splitIntoLines(startMs: Long, endMs: Long, text: String): List<CaptionSegment> {
        val words = text.trim().split(Regex("\\s+"))
        val lines = words.chunked(4).map { it.joinToString(" ") }
        val span = (endMs - startMs).coerceAtLeast(1)
        val per = span / lines.size
        return lines.mapIndexed { i, line ->
            CaptionSegment(startMs + i * per, if (i == lines.lastIndex) endMs else startMs + (i + 1) * per, line)
        }
    }
}
