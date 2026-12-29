#include <jni.h>
#include <android/log.h>
#include <sched.h>
#include <stdio.h>

#include <algorithm>
#include <atomic>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

#include "tinyasr.h"
#include "tinylid.h"

// Telegram TinyASR (`dkaraush/tinyasr`) JNI bridge for Hex Android.
// Supports English (`en-es-it-pt.tzf`) and Hindi (`hi-mr-ur.tzf`) packs on CPU.
// Privacy: never logs audio or transcribed words to logcat.

namespace {

std::atomic<jlong> g_abandoned{0};
std::mutex g_err_mutex;
std::string g_last_error;

void set_error(const char *msg) {
    std::lock_guard<std::mutex> lock(g_err_mutex);
    g_last_error = msg ? msg : "";
}

int pin_to_big_cores() {
    int cap[CPU_SETSIZE];
    int n = 0;
    int max_cap = 0;
    int big = 0;
    for (; n < CPU_SETSIZE; ++n) {
        char path[64];
        snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE *f = fopen(path, "r");
        if (!f) break;
        if (fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
        fclose(f);
        if (cap[n] > max_cap) max_cap = cap[n];
    }
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int i = 0; i < n; ++i) {
        if (max_cap > 0 && cap[i] * 10 >= max_cap * 9) {
            CPU_SET(i, &set);
            ++big;
        }
    }
    if (big > 0) sched_setaffinity(0, sizeof(set), &set);
    return big;
}

std::string unescape_json_string(const std::string &s, size_t &pos) {
    std::string out;
    while (pos < s.size() && s[pos] != '"') {
        if (s[pos] == '\\' && pos + 1 < s.size()) {
            char next = s[++pos];
            switch (next) {
                case '"': out.push_back('"'); break;
                case '\\': out.push_back('\\'); break;
                case '/': out.push_back('/'); break;
                case 'n': out.push_back('\n'); break;
                case 'r': out.push_back('\r'); break;
                case 't': out.push_back('\t'); break;
                case 'u': {
                    if (pos + 4 < s.size()) {
                        unsigned int cp = 0;
                        if (sscanf(s.c_str() + pos + 1, "%4x", &cp) == 1) {
                            pos += 4;
                            if (cp < 0x80) {
                                out.push_back(static_cast<char>(cp));
                            } else if (cp < 0x800) {
                                out.push_back(static_cast<char>(0xC0 | (cp >> 6)));
                                out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
                            } else {
                                out.push_back(static_cast<char>(0xE0 | (cp >> 12)));
                                out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
                                out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
                            }
                        }
                    }
                    break;
                }
                default: out.push_back(next); break;
            }
        } else {
            out.push_back(s[pos]);
        }
        ++pos;
    }
    if (pos < s.size() && s[pos] == '"') ++pos;
    return out;
}

void append_words_from_json(const char *json, std::string &full_text) {
    if (!json || !*json) return;
    std::string s(json);
    const std::string key = "\"text\":\"";
    size_t pos = 0;
    while ((pos = s.find(key, pos)) != std::string::npos) {
        pos += key.size();
        std::string word = unescape_json_string(s, pos);
        if (word.empty()) continue;
        if (!full_text.empty() && word != "\n" && word != "\n\n" &&
            full_text.back() != '\n') {
            full_text.push_back(' ');
        }
        full_text.append(word);
    }
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_ly_anoma_hex_speech_TinyAsr_load(
    JNIEnv *env, jobject, jstring asr_path, jstring vad_path, jstring para_path, jint threads
) {
    set_error("");
    const char *asr = asr_path ? env->GetStringUTFChars(asr_path, nullptr) : nullptr;
    const char *vad = vad_path ? env->GetStringUTFChars(vad_path, nullptr) : nullptr;
    if (!asr || !vad) {
        if (asr) env->ReleaseStringUTFChars(asr_path, asr);
        if (vad) env->ReleaseStringUTFChars(vad_path, vad);
        set_error("missing asr or vad model path");
        return 0;
    }

    char err[512] = {0};
    tinyasr_models *models = tinyasr_load_file(asr, vad, err, sizeof(err));
    env->ReleaseStringUTFChars(asr_path, asr);
    env->ReleaseStringUTFChars(vad_path, vad);

    if (!models) {
        set_error(err[0] ? err : "tinyasr_load_file failed");
        return 0;
    }

    int big = pin_to_big_cores();
    int use_threads = threads > 0 ? std::clamp<int>(threads, 1, 4) : (big > 0 ? std::min(big, 4) : 2);
    tinyasr_set_threads(models, static_cast<uint32_t>(use_threads));

    if (para_path) {
        const char *para = env->GetStringUTFChars(para_path, nullptr);
        if (para && para[0] != '\0') {
            char perr[256] = {0};
            if (!tinyasr_set_para_file(models, para, perr, sizeof(perr))) {
                __android_log_print(ANDROID_LOG_WARN, "HexSpeech", "tinypar load skipped");
            }
        }
        if (para) env->ReleaseStringUTFChars(para_path, para);
    }

    return reinterpret_cast<jlong>(models);
}

extern "C" JNIEXPORT void JNICALL
Java_ly_anoma_hex_speech_TinyAsr_free(JNIEnv *, jobject, jlong handle) {
    tinyasr_free(reinterpret_cast<tinyasr_models *>(handle));
}

extern "C" JNIEXPORT void JNICALL
Java_ly_anoma_hex_speech_TinyAsr_abort(JNIEnv *, jobject, jlong job) {
    g_abandoned.store(job);
}

extern "C" JNIEXPORT jstring JNICALL
Java_ly_anoma_hex_speech_TinyAsr_lastError(JNIEnv *env, jobject) {
    std::lock_guard<std::mutex> lock(g_err_mutex);
    if (g_last_error.empty()) return nullptr;
    return env->NewStringUTF(g_last_error.c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_ly_anoma_hex_speech_TinyAsr_decode(
    JNIEnv *env, jobject, jlong handle, jshortArray samples, jint count, jstring language, jint beam, jlong job
) {
    auto *models = reinterpret_cast<tinyasr_models *>(handle);
    if (!models || !samples || count < 1 || count > env->GetArrayLength(samples) || !language) {
        set_error("invalid decode arguments");
        return nullptr;
    }

    const char *lang = env->GetStringUTFChars(language, nullptr);
    if (!lang) {
        set_error("failed to read language string");
        return nullptr;
    }

    char err[512] = {0};
    tinyasr_file *file = tinyasr_file_new(
        models,
        lang,
        beam > 0 ? static_cast<uint32_t>(beam) : 0,
        err,
        sizeof(err)
    );
    env->ReleaseStringUTFChars(language, lang);

    if (!file) {
        set_error(err[0] ? err : "tinyasr_file_new failed");
        return nullptr;
    }

    // Prepend 0.5 s of silence to avoid upstream VAD onset trimming at t=0.
    static constexpr size_t kOnsetPad = 8000;
    std::vector<float> pcm(kOnsetPad + static_cast<size_t>(count), 0.0f);
    jshort page[2048];
    for (int i = 0; i < count; i += 2048) {
        const int n = std::min(2048, count - i);
        env->GetShortArrayRegion(samples, i, n, page);
        if (env->ExceptionCheck()) {
            tinyasr_file_free(file);
            return nullptr;
        }
        for (int j = 0; j < n; ++j) {
            pcm[kOnsetPad + i + j] = static_cast<float>(page[j]) / 32768.0f;
        }
    }

    tinyasr_file_push(file, pcm.data(), pcm.size());
    tinyasr_file_finish(file);

    std::string full_text;
    while (true) {
        if (g_abandoned.load() == job) {
            tinyasr_file_free(file);
            return nullptr;
        }
        const char *piece = tinyasr_file_next(file);
        if (!piece) break;
        append_words_from_json(piece, full_text);
    }

    tinyasr_file_free(file);
    return env->NewStringUTF(full_text.c_str());
}

namespace {

std::vector<uint8_t> read_file_bytes(const char *path) {
    FILE *f = fopen(path, "rb");
    if (!f) return {};
    fseek(f, 0, SEEK_END);
    long sz = ftell(f);
    if (sz <= 0) {
        fclose(f);
        return {};
    }
    fseek(f, 0, SEEK_SET);
    std::vector<uint8_t> buf(static_cast<size_t>(sz));
    size_t got = fread(buf.data(), 1, buf.size(), f);
    fclose(f);
    if (got != buf.size()) return {};
    return buf;
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_ly_anoma_hex_speech_TinyAsr_loadLid(
    JNIEnv *env, jobject, jstring lid_path, jstring vad_path, jint threads
) {
    const char *lid_p = lid_path ? env->GetStringUTFChars(lid_path, nullptr) : nullptr;
    if (!lid_p) return 0;
    std::vector<uint8_t> lid_bytes = read_file_bytes(lid_p);
    env->ReleaseStringUTFChars(lid_path, lid_p);
    if (lid_bytes.empty()) {
        set_error("failed to read tinylid.bin");
        return 0;
    }

    TinylidModel *lid = tinylid_load(lid_bytes.data(), lid_bytes.size());
    if (!lid) {
        set_error("tinylid_load failed");
        return 0;
    }

    int use_threads = threads > 0 ? std::clamp<int>(threads, 1, 4) : 2;
    tinylid_set_threads(lid, static_cast<uint32_t>(use_threads));

    if (vad_path) {
        const char *vad_p = env->GetStringUTFChars(vad_path, nullptr);
        if (vad_p && vad_p[0] != '\0') {
            std::vector<uint8_t> vad_bytes = read_file_bytes(vad_p);
            if (!vad_bytes.empty()) {
                tinylid_set_vad(lid, vad_bytes.data(), vad_bytes.size());
            }
        }
        if (vad_p) env->ReleaseStringUTFChars(vad_path, vad_p);
    }

    return reinterpret_cast<jlong>(lid);
}

extern "C" JNIEXPORT void JNICALL
Java_ly_anoma_hex_speech_TinyAsr_freeLid(JNIEnv *, jobject, jlong handle) {
    tinylid_free(reinterpret_cast<TinylidModel *>(handle));
}

extern "C" JNIEXPORT jstring JNICALL
Java_ly_anoma_hex_speech_TinyAsr_detectLanguage(
    JNIEnv *env, jobject, jlong handle, jshortArray samples, jint count, jstring candidates
) {
    auto *lid = reinterpret_cast<TinylidModel *>(handle);
    if (!lid || !samples || count < 1 || count > env->GetArrayLength(samples)) return nullptr;

    std::vector<float> pcm(static_cast<size_t>(count));
    jshort page[2048];
    for (int i = 0; i < count; i += 2048) {
        const int n = std::min(2048, count - i);
        env->GetShortArrayRegion(samples, i, n, page);
        if (env->ExceptionCheck()) return nullptr;
        for (int j = 0; j < n; ++j) {
            pcm[i + j] = static_cast<float>(page[j]) / 32768.0f;
        }
    }

    const char *cand = candidates ? env->GetStringUTFChars(candidates, nullptr) : "en,hi";
    char lang_out[32] = {0};
    float prob = 0.0f;
    int32_t rc = tinylid_detect(lid, pcm.data(), pcm.size(), cand ? cand : "en,hi", lang_out, sizeof(lang_out), &prob);
    if (candidates && cand) env->ReleaseStringUTFChars(candidates, cand);

    if (rc != 1 || lang_out[0] == '\0') return nullptr;
    return env->NewStringUTF(lang_out);
}
