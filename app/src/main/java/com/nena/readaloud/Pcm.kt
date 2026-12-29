package com.nena.readaloud

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack

object Pcm {
    fun track(sr: Int): AudioTrack {
        if (sr <= 0) throw IllegalArgumentException("采样率无效:$sr")
        val min = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val size = maxOf(if (min > 0) min * 2 else 0, sr * 2)
        val t = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
                )
                .setAudioFormat(
                    AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(sr).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
                )
                .setBufferSizeInBytes(size)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (e: Throwable) {
            Voices.appCtx?.let {
                Voices.recordError(it, "播放器创建失败", "采样率 " + sr + ",缓冲 " + size + ",最小缓冲 " + min + "\n" + Voices.describe(e))
            }
            throw e
        }
        try {
            t.setVolume(1f)
        } catch (e: Throwable) {
        }
        Thread {
            try {
                Thread.sleep(6000)
                if (t.state == AudioTrack.STATE_INITIALIZED && t.playState == AudioTrack.PLAYSTATE_PLAYING && t.playbackHeadPosition == 0) {
                    val c: Context? = Voices.appCtx
                    var vol = ""
                    if (c != null) {
                        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                        vol = "媒体音量 " + am.getStreamVolume(AudioManager.STREAM_MUSIC) + "/" + am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    }
                    Voices.appCtx?.let {
                        Voices.recordError(
                            it, "播放器 6 秒内没有推进",
                            "播放器已启动但播放头仍为 0:可能合成很慢,也可能音频数据没有写进去。\n采样率 " + sr + ",缓冲 " + size + "。" + vol
                        )
                    }
                }
            } catch (e: Throwable) {
            }
        }.start()
        return t
    }
}
