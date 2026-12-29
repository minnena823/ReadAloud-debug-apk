package com.nena.readaloud

object PiperPlusNative {
    @JvmField
    var ortNote: String = ""

    init {
        try {
            System.loadLibrary("onnxruntime")
        } catch (e: Throwable) {
            ortNote = e.javaClass.simpleName + ": " + (e.message ?: "")
        }
        try {
            System.loadLibrary("piper_plus_jni")
        } catch (e: UnsatisfiedLinkError) {
            throw UnsatisfiedLinkError(
                (e.message ?: "") + " | 预先加载 libonnxruntime.so: " + (if (ortNote.isEmpty()) "成功" else "失败 " + ortNote)
            )
        }
    }

    external fun create(model: String, config: String?, dict: String?): Long
    external fun synth(handle: Long, text: String, sid: Int, lengthScale: Float): FloatArray
    external fun sampleRate(handle: Long): Int
    external fun free(handle: Long)
}
