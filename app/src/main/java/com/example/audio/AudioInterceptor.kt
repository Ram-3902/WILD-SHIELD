package com.example.audio

import android.os.Handler
import android.os.Looper
import android.util.Log
import im.zego.zegoexpress.ZegoExpressEngine
import im.zego.zegoexpress.callback.IZegoAudioDataHandler
import im.zego.zegoexpress.constants.ZegoAudioChannel
import im.zego.zegoexpress.constants.ZegoAudioDataCallbackBitMask
import im.zego.zegoexpress.constants.ZegoAudioSampleRate
import im.zego.zegoexpress.entity.ZegoAudioFrameParam
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

private const val TAG = "WildShieldAudio"
private const val PCM_WINDOW_BYTES = 4 * 16000 * 2 // 4 seconds of 16 kHz, 16-bit mono PCM (128,000 bytes)
private const val MAX_ENGINE_RETRIES = 15
private const val RETRY_DELAY_MS = 300L

private val mainHandler = Handler(Looper.getMainLooper())
@Volatile
private var interceptActive = false

fun startAudioIntercept(webSocketClient: AudioWebSocketClient) {
    interceptActive = true
    attachWhenEngineReady(webSocketClient, attempt = 0)
}

private fun attachWhenEngineReady(webSocketClient: AudioWebSocketClient, attempt: Int) {
    if (!interceptActive) return

    val engine = ZegoExpressEngine.getEngine()
    if (engine == null) {
        if (attempt < MAX_ENGINE_RETRIES) {
            mainHandler.postDelayed({ attachWhenEngineReady(webSocketClient, attempt + 1) }, RETRY_DELAY_MS)
        } else {
            Log.e(TAG, "ZegoExpressEngine unavailable after $MAX_ENGINE_RETRIES attempts")
        }
        return
    }

    val param = ZegoAudioFrameParam().apply {
        channel = ZegoAudioChannel.MONO
        sampleRate = ZegoAudioSampleRate.ZEGO_AUDIO_SAMPLE_RATE_16K
    }

    val bitmask = ZegoAudioDataCallbackBitMask.PLAYER.value()
    engine.startAudioDataObserver(bitmask, param)

    val pcmAccumulator = ByteArrayOutputStream(PCM_WINDOW_BYTES * 2)

    engine.setAudioDataHandler(object : IZegoAudioDataHandler() {
        override fun onPlayerAudioData(data: ByteBuffer, dataLength: Int, param: ZegoAudioFrameParam, streamID: String) {
            if (!interceptActive) return
            val bytesToRead = minOf(dataLength, data.remaining())
            if (bytesToRead <= 0) return

            val pcmBytes = ByteArray(bytesToRead)
            data.get(pcmBytes)

            synchronized(pcmAccumulator) {
                pcmAccumulator.write(pcmBytes)
                if (pcmAccumulator.size() >= PCM_WINDOW_BYTES) {
                    val buffered = pcmAccumulator.toByteArray()
                    var offset = 0
                    while (buffered.size - offset >= PCM_WINDOW_BYTES) {
                        Log.d(TAG, "Sending $PCM_WINDOW_BYTES PCM bytes to backend")
                        webSocketClient.sendRawAudio(buffered.copyOfRange(offset, offset + PCM_WINDOW_BYTES))
                        offset += PCM_WINDOW_BYTES
                    }
                    pcmAccumulator.reset()
                    if (offset < buffered.size) {
                        pcmAccumulator.write(buffered, offset, buffered.size - offset)
                    }
                }
            }
        }

        override fun onCapturedAudioData(data: ByteBuffer, dataLength: Int, param: ZegoAudioFrameParam) {}
        override fun onMixedAudioData(data: ByteBuffer, dataLength: Int, param: ZegoAudioFrameParam) {}
    })
    Log.d(TAG, "Audio data observer attached on attempt ${attempt + 1}")
}

fun stopAudioIntercept() {
    interceptActive = false
    mainHandler.removeCallbacksAndMessages(null)
    val engine = ZegoExpressEngine.getEngine() ?: return
    engine.stopAudioDataObserver()
    engine.setAudioDataHandler(null)
    Log.d(TAG, "Audio data observer stopped")
}