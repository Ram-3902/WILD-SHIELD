package com.example.audio

import im.zego.zegoexpress.ZegoExpressEngine
import im.zego.zegoexpress.callback.IZegoAudioDataHandler
import im.zego.zegoexpress.constants.ZegoAudioChannel
import im.zego.zegoexpress.constants.ZegoAudioDataCallbackBitMask
import im.zego.zegoexpress.constants.ZegoAudioSampleRate
import im.zego.zegoexpress.entity.ZegoAudioFrameParam
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

private const val PCM_WINDOW_BYTES = 4 * 16000 * 2 // 4 seconds of 16 kHz, 16-bit mono PCM (128,000 bytes)

fun startAudioIntercept(webSocketClient: AudioWebSocketClient) {
    val engine = ZegoExpressEngine.getEngine() ?: return

    val param = ZegoAudioFrameParam().apply {
        channel = ZegoAudioChannel.MONO
        sampleRate = ZegoAudioSampleRate.ZEGO_AUDIO_SAMPLE_RATE_16K
    }

    val bitmask = ZegoAudioDataCallbackBitMask.PLAYER.value()

    engine.startAudioDataObserver(bitmask, param)

    val pcmAccumulator = ByteArrayOutputStream(PCM_WINDOW_BYTES * 2)

    engine.setAudioDataHandler(object : IZegoAudioDataHandler() {
        override fun onPlayerAudioData(data: ByteBuffer, dataLength: Int, param: ZegoAudioFrameParam, streamID: String) {
            if (dataLength <= 0) return
            val pcmBytes = ByteArray(dataLength)
            data.get(pcmBytes)

            synchronized(pcmAccumulator) {
                pcmAccumulator.write(pcmBytes)
                if (pcmAccumulator.size() >= PCM_WINDOW_BYTES) {
                    val buffered = pcmAccumulator.toByteArray()
                    var offset = 0
                    while (buffered.size - offset >= PCM_WINDOW_BYTES) {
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
}

fun stopAudioIntercept() {
    val engine = ZegoExpressEngine.getEngine() ?: return
    engine.stopAudioDataObserver()
    engine.setAudioDataHandler(null)
}