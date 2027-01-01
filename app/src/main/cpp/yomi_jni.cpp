// hoshidicts 的 JNI 桥。字符串一律用 UTF-8 字节数组传递,避免 JNI 改良版 UTF-8 弄坏生僻字。
#include <jni.h>

#include <cstdio>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

#include "hoshidicts/deconjugator.hpp"
#include "hoshidicts/importer.hpp"
#include "hoshidicts/lookup.hpp"
#include "hoshidicts/query.hpp"

namespace {

struct Session {
  DictionaryQuery query;
  Deconjugator deconjugator;
  Lookup lookup{query, deconjugator};
};

std::mutex gLock;
std::unique_ptr<Session> gSession;

std::string str(JNIEnv* env, jbyteArray a) {
  if (!a) return {};
  jsize n = env->GetArrayLength(a);
  std::string s(static_cast<size_t>(n), '\0');
  env->GetByteArrayRegion(a, 0, n, reinterpret_cast<jbyte*>(s.data()));
  return s;
}

jbyteArray bytes(JNIEnv* env, const char* p, size_t n) {
  jbyteArray a = env->NewByteArray(static_cast<jsize>(n));
  if (a && n) env->SetByteArrayRegion(a, 0, static_cast<jsize>(n), reinterpret_cast<const jbyte*>(p));
  return a;
}

jbyteArray bytes(JNIEnv* env, const std::string& s) { return bytes(env, s.data(), s.size()); }

void quote(std::string& o, const std::string& s) {
  o += '"';
  for (unsigned char c : s) {
    if (c == '"') o += "\\\"";
    else if (c == '\\') o += "\\\\";
    else if (c == '\n') o += "\\n";
    else if (c == '\r') o += "\\r";
    else if (c == '\t') o += "\\t";
    else if (c < 0x20) {
      char buf[8];
      std::snprintf(buf, sizeof buf, "\\u%04x", c);
      o += buf;
    } else o += static_cast<char>(c);
  }
  o += '"';
}

void field(std::string& o, const char* key, const std::string& v) {
  o += '"';
  o += key;
  o += "\":";
  quote(o, v);
}

void term(std::string& o, const LookupResult& r) {
  o += '{';
  field(o, "matched", r.matched);
  o += ',';
  field(o, "deinflected", r.deinflected);
  o += ",\"process\":[";
  for (size_t i = 0; i < r.process.size(); ++i) {
    if (i) o += ',';
    quote(o, r.process[i]);
  }
  o += "],\"pp\":" + std::to_string(r.preprocessor_steps) + ',';
  field(o, "expression", r.term.expression);
  o += ',';
  field(o, "reading", r.term.reading);
  o += ",\"glossaries\":[";
  bool first = true;
  for (const auto& g : r.term.glossaries) {
    if (!first) o += ',';
    first = false;
    o += '{';
    field(o, "dict", g.dict_name);
    o += ',';
    field(o, "glossary", g.glossary);
    o += ',';
    field(o, "dtags", g.definition_tags);
    o += ',';
    field(o, "ttags", g.term_tags);
    o += '}';
  }
  o += "],\"freqs\":[";
  first = true;
  for (const auto& f : r.term.frequencies) {
    if (!first) o += ',';
    first = false;
    o += '{';
    field(o, "dict", f.dict_name);
    o += ",\"values\":[";
    for (size_t i = 0; i < f.frequencies.size(); ++i) {
      if (i) o += ',';
      o += "{\"v\":" + std::to_string(f.frequencies[i].value) + ',';
      field(o, "d", f.frequencies[i].display_value);
      o += '}';
    }
    o += "]}";
  }
  o += "],\"pitches\":[";
  first = true;
  for (const auto& p : r.term.pitches) {
    if (!first) o += ',';
    first = false;
    o += '{';
    field(o, "dict", p.dict_name);
    o += ",\"pos\":[";
    for (size_t i = 0; i < p.pitch_positions.size(); ++i) {
      if (i) o += ',';
      o += std::to_string(p.pitch_positions[i]);
    }
    o += "]}";
  }
  o += "]}";
}

}  // namespace

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_nena_readaloud_YomiNative_importZip(JNIEnv* env, jobject, jbyteArray zip, jbyteArray out, jboolean lowRam) {
  std::string o = "{";
  try {
    ImportResult r = dictionary_importer::import(str(env, zip), str(env, out), lowRam);
    o += std::string("\"ok\":") + (r.success ? "true" : "false") + ',';
    field(o, "title", r.title);
    o += ",\"terms\":" + std::to_string(r.term_count);
    o += ",\"metas\":" + std::to_string(r.meta_count);
    o += ",\"kanji\":" + std::to_string(r.kanji_count) + ',';
    std::string err;
    for (const auto& e : r.errors) err += e + "; ";
    field(o, "error", err);
  } catch (const std::exception& e) {
    o = "{\"ok\":false,";
    field(o, "error", e.what());
  } catch (...) {
    o = "{\"ok\":false,\"error\":\"unknown\"";
  }
  o += '}';
  return bytes(env, o);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_nena_readaloud_YomiNative_load(JNIEnv* env, jobject, jobjectArray paths, jintArray types) {
  std::lock_guard<std::mutex> lock(gLock);
  try {
    auto session = std::make_unique<Session>();
    jsize n = env->GetArrayLength(paths);
    std::vector<jint> kind(static_cast<size_t>(n));
    env->GetIntArrayRegion(types, 0, n, kind.data());
    for (jsize i = 0; i < n; ++i) {
      auto item = static_cast<jbyteArray>(env->GetObjectArrayElement(paths, i));
      std::string p = str(env, item);
      env->DeleteLocalRef(item);
      // 一本词典可能同时含释义、词频、音调
      if (kind[i] & 1) session->query.add_term_dict(p);
      if (kind[i] & 2) session->query.add_freq_dict(p);
      if (kind[i] & 4) session->query.add_pitch_dict(p);
      if (kind[i] & 8) session->query.add_kanji_dict(p);
    }
    gSession = std::move(session);
    return JNI_TRUE;
  } catch (...) {
    gSession.reset();
    return JNI_FALSE;
  }
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_nena_readaloud_YomiNative_lookup(JNIEnv* env, jobject, jbyteArray text, jint max, jint scan) {
  std::lock_guard<std::mutex> lock(gLock);
  std::string o = "[";
  if (gSession) {
    try {
      auto results = gSession->lookup.lookup(str(env, text), max, static_cast<size_t>(scan));
      for (size_t i = 0; i < results.size(); ++i) {
        if (i) o += ',';
        term(o, results[i]);
      }
    } catch (...) {
      o = "[";
    }
  }
  o += ']';
  return bytes(env, o);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_nena_readaloud_YomiNative_styles(JNIEnv* env, jobject) {
  std::lock_guard<std::mutex> lock(gLock);
  std::string o = "{";
  if (gSession) {
    bool first = true;
    for (const auto& s : gSession->query.get_styles()) {
      if (!first) o += ',';
      first = false;
      quote(o, s.dict_name);
      o += ':';
      quote(o, s.styles);
    }
  }
  o += '}';
  return bytes(env, o);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_nena_readaloud_YomiNative_media(JNIEnv* env, jobject, jbyteArray dict, jbyteArray path) {
  std::lock_guard<std::mutex> lock(gLock);
  if (!gSession) return nullptr;
  try {
    auto data = gSession->query.get_media_file(str(env, dict), str(env, path));
    if (data.empty()) return nullptr;
    return bytes(env, data.data(), data.size());
  } catch (...) {
    return nullptr;
  }
}
