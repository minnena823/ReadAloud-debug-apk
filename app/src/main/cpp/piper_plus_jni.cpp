#include <jni.h>
#include <cstring>
#include <string>
#include <android/log.h>

#include "piper_plus.h"

#define LOG_TAG "PiperPlusJNI"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

class StrGuard {
    JNIEnv *env_;
    jstring jstr_;
    const char *str_;
    StrGuard(const StrGuard &) = delete;
    StrGuard &operator=(const StrGuard &) = delete;
public:
    StrGuard(JNIEnv *env, jstring jstr)
        : env_(env), jstr_(jstr), str_(jstr ? env->GetStringUTFChars(jstr, nullptr) : nullptr) {}
    ~StrGuard() { if (str_) env_->ReleaseStringUTFChars(jstr_, str_); }
    const char *get() const { return str_; }
};

static void throwErr(JNIEnv *env, const char *fallback) {
    const char *msg = piper_plus_get_last_error();
    if (!msg || msg[0] == '\0') msg = fallback;
    jclass ex = env->FindClass("java/lang/RuntimeException");
    if (ex) env->ThrowNew(ex, msg);
}

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_nena_readaloud_PiperPlusNative_create(JNIEnv *env, jobject, jstring model, jstring config, jstring dict) {
    StrGuard m(env, model);
    StrGuard c(env, config);
    StrGuard d(env, dict);
    if (!m.get()) { throwErr(env, "model path is null"); return 0; }
    PiperPlusConfig cfg;
    memset(&cfg, 0, sizeof(cfg));
    cfg.model_path = m.get();
    cfg.config_path = c.get();
    cfg.dict_dir = d.get();
    cfg.provider = "cpu";
    cfg.num_threads = 4;
    PiperPlusEngine *engine = nullptr;
    PiperPlusStatus st = piper_plus_create(&cfg, &engine);
    if (st != PIPER_PLUS_OK || engine == nullptr) {
        throwErr(env, "piper_plus_create failed");
        return 0;
    }
    return reinterpret_cast<jlong>(engine);
}

JNIEXPORT void JNICALL
Java_com_nena_readaloud_PiperPlusNative_setLanguage(JNIEnv *env, jobject, jlong handle, jstring lang) {
    auto *engine = reinterpret_cast<PiperPlusEngine *>(handle);
    StrGuard l(env, lang);
    PiperPlusStatus st = piper_plus_set_language(engine, l.get());
    if (st != PIPER_PLUS_OK) throwErr(env, "set_language failed");
}

JNIEXPORT jfloatArray JNICALL
Java_com_nena_readaloud_PiperPlusNative_synth(JNIEnv *env, jobject, jlong handle, jstring text, jint sid, jfloat lengthScale) {
    auto *engine = reinterpret_cast<PiperPlusEngine *>(handle);
    StrGuard t(env, text);
    if (!t.get()) { throwErr(env, "text is null"); return nullptr; }
    PiperPlusSynthOptions opts = piper_plus_default_options();
    opts.speaker_id = static_cast<int32_t>(sid);
    if (lengthScale > 0.0f) opts.length_scale = lengthScale;
    float *samples = nullptr;
    int32_t n = 0;
    int32_t sr = 0;
    PiperPlusStatus st = piper_plus_synthesize(engine, t.get(), &opts, &samples, &n, &sr);
    if (st != PIPER_PLUS_OK) { throwErr(env, "synthesize failed"); return nullptr; }
    jfloatArray out = env->NewFloatArray(n > 0 ? n : 0);
    if (out != nullptr && n > 0 && samples != nullptr) env->SetFloatArrayRegion(out, 0, n, samples);
    if (samples != nullptr) piper_plus_free_audio(samples);
    return out;
}

JNIEXPORT jint JNICALL
Java_com_nena_readaloud_PiperPlusNative_sampleRate(JNIEnv *, jobject, jlong handle) {
    return piper_plus_sample_rate(reinterpret_cast<PiperPlusEngine *>(handle));
}

JNIEXPORT void JNICALL
Java_com_nena_readaloud_PiperPlusNative_free(JNIEnv *, jobject, jlong handle) {
    if (handle != 0) piper_plus_free(reinterpret_cast<PiperPlusEngine *>(handle));
}

}
