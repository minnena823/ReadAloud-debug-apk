package com.nena.readaloud

object PiperPlusNative {
    init {
        System.loadLibrary("piper_plus_jni")
    }

    external fun create(model: String, config: String?, dict: String?): Long
    external fun setLanguage(handle: Long, lang: String?)
    external fun synth(handle: Long, text: String, sid: Int, lengthScale: Float): FloatArray
    external fun sampleRate(handle: Long): Int
    external fun free(handle: Long)
}
