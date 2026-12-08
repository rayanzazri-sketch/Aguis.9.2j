// JNI bridge: com.futurix.jarvis.models.LlamaBridge  <->  llama.cpp
// Written against the llama.cpp API that has llama_model_load_from_file / llama_init_from_model /
// llama_vocab / llama_sampler_* (builds from roughly early-to-mid 2025). Text crosses JNI as raw UTF-8 byte
// arrays (never NewStringUTF) so emoji and Arabic cannot corrupt the JVM.
#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <string>
#include <vector>
#include "llama.h"

#define TAG "JarvisLlama"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)

struct Handle {
    llama_model *model;
    const llama_vocab *vocab;
    int n_ctx;
    int n_threads;
};

static void throw_rt(JNIEnv *env, const char *msg) {
    jclass c = env->FindClass("java/lang/RuntimeException");
    if (c) env->ThrowNew(c, msg);
}

static std::string bytes_to_string(JNIEnv *env, jbyteArray a) {
    jsize n = env->GetArrayLength(a);
    std::string s((size_t) n, '\0');
    if (n > 0) env->GetByteArrayRegion(a, 0, n, reinterpret_cast<jbyte *>(&s[0]));
    return s;
}

static jbyteArray string_to_bytes(JNIEnv *env, const std::string &s) {
    jbyteArray a = env->NewByteArray((jsize) s.size());
    if (a && !s.empty()) env->SetByteArrayRegion(a, 0, (jsize) s.size(), reinterpret_cast<const jbyte *>(s.data()));
    return a;
}

// Length of the longest prefix that does not end in the middle of a UTF-8 sequence.
static size_t utf8_complete_len(const std::string &s) {
    size_t n = s.size();
    for (size_t back = 1; back <= 4 && back <= n; back++) {
        unsigned char c = (unsigned char) s[n - back];
        if ((c & 0xC0) == 0x80) continue;  // continuation byte, keep looking for the lead byte
        size_t need = (c >= 0xF0) ? 4 : (c >= 0xE0) ? 3 : (c >= 0xC0) ? 2 : 1;
        return need > back ? n - back : n;
    }
    return n;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_futurix_jarvis_models_LlamaBridge_load(JNIEnv *env, jobject, jstring jpath, jint nCtx, jint nThreads) {
    static bool inited = false;
    if (!inited) { llama_backend_init(); inited = true; }
    const char *path = env->GetStringUTFChars(jpath, nullptr);
    llama_model_params mp = llama_model_default_params();
    mp.use_mmap = true;
    llama_model *m = llama_model_load_from_file(path, mp);
    env->ReleaseStringUTFChars(jpath, path);
    if (!m) {
        throw_rt(env, "Failed to load the model (unsupported architecture, corrupt file, or not enough memory)");
        return 0;
    }
    auto *h = new Handle{m, llama_model_get_vocab(m), (int) nCtx, (int) nThreads};
    LOGI("model loaded, n_ctx=%d threads=%d", h->n_ctx, h->n_threads);
    return (jlong) h;
}

extern "C" JNIEXPORT void JNICALL
Java_com_futurix_jarvis_models_LlamaBridge_free(JNIEnv *, jobject, jlong handle) {
    auto *h = (Handle *) handle;
    if (!h) return;
    llama_model_free(h->model);
    delete h;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_futurix_jarvis_models_LlamaBridge_applyTemplate(JNIEnv *env, jobject, jlong handle, jobjectArray roles, jobjectArray contents) {
    auto *h = (Handle *) handle;
    const char *tmpl = llama_model_chat_template(h->model, nullptr);
    if (!tmpl) return nullptr;
    jsize n = env->GetArrayLength(roles);
    std::vector<std::string> r((size_t) n), c((size_t) n);
    std::vector<llama_chat_message> msgs((size_t) n);
    for (jsize i = 0; i < n; i++) {
        jstring jr = (jstring) env->GetObjectArrayElement(roles, i);
        const char *rs = env->GetStringUTFChars(jr, nullptr);
        r[i] = rs;
        env->ReleaseStringUTFChars(jr, rs);
        env->DeleteLocalRef(jr);
        jbyteArray jc = (jbyteArray) env->GetObjectArrayElement(contents, i);
        c[i] = bytes_to_string(env, jc);
        env->DeleteLocalRef(jc);
        msgs[i] = {r[i].c_str(), c[i].c_str()};
    }
    int32_t len = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true, nullptr, 0);
    if (len < 0) return nullptr;  // template not supported: Kotlin falls back to ChatML
    std::string out((size_t) len + 1, '\0');
    len = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true, &out[0], (int32_t) out.size());
    if (len < 0) return nullptr;
    out.resize((size_t) len);
    return string_to_bytes(env, out);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_futurix_jarvis_models_LlamaBridge_generate(JNIEnv *env, jobject, jlong handle, jbyteArray jprompt, jint maxTokens, jfloat temp, jobject sink) {
    auto *h = (Handle *) handle;
    std::string prompt = bytes_to_string(env, jprompt);
    jclass sc = env->GetObjectClass(sink);
    jmethodID onTok = env->GetMethodID(sc, "onToken", "([B)Z");
    if (!onTok) { throw_rt(env, "TokenSink.onToken not found (check ProGuard keep rules)"); return -1; }

    int n_prompt = -llama_tokenize(h->vocab, prompt.c_str(), (int32_t) prompt.size(), nullptr, 0, true, true);
    if (n_prompt <= 0) { throw_rt(env, "Tokenization failed"); return -1; }
    if (n_prompt >= h->n_ctx) {
        throw_rt(env, "The conversation is longer than the context window. Increase the context size or start a new chat.");
        return -1;
    }
    std::vector<llama_token> toks((size_t) n_prompt);
    if (llama_tokenize(h->vocab, prompt.c_str(), (int32_t) prompt.size(), toks.data(), (int32_t) toks.size(), true, true) < 0) {
        throw_rt(env, "Tokenization failed");
        return -1;
    }

    // A fresh context per call: no stale KV cache, and its memory is released as soon as the answer is done.
    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = (uint32_t) h->n_ctx;
    cp.n_batch = 512;
    cp.n_threads = h->n_threads;
    cp.n_threads_batch = h->n_threads;
    llama_context *ctx = llama_init_from_model(h->model, cp);
    if (!ctx) { throw_rt(env, "Could not create the context (out of memory? try a smaller context size)"); return -1; }

    llama_sampler *smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    if (temp > 0.01f) {
        llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
        llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.95f, 1));
        llama_sampler_chain_add(smpl, llama_sampler_init_temp(temp));
        llama_sampler_chain_add(smpl, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    } else {
        llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
    }

    std::string error, pending;
    int generated = 0;
    do {
        for (int i = 0; i < n_prompt; i += (int) cp.n_batch) {
            int n = std::min((int) cp.n_batch, n_prompt - i);
            llama_batch b = llama_batch_get_one(toks.data() + i, n);
            if (llama_decode(ctx, b) != 0) { error = "llama_decode failed while reading the prompt"; break; }
        }
        if (!error.empty()) break;

        int max_new = std::min((int) maxTokens, h->n_ctx - n_prompt);
        while (generated < max_new) {
            llama_token tok = llama_sampler_sample(smpl, ctx, -1);
            if (llama_vocab_is_eog(h->vocab, tok)) break;
            char buf[256];
            int n = llama_token_to_piece(h->vocab, tok, buf, sizeof(buf), 0, false);
            if (n < 0) { error = "llama_token_to_piece failed"; break; }
            pending.append(buf, (size_t) n);
            generated++;
            size_t ok_len = utf8_complete_len(pending);
            if (ok_len > 0) {
                jbyteArray arr = string_to_bytes(env, pending.substr(0, ok_len));
                pending.erase(0, ok_len);
                jboolean cont = env->CallBooleanMethod(sink, onTok, arr);
                env->DeleteLocalRef(arr);
                if (env->ExceptionCheck()) { env->ExceptionClear(); break; }
                if (!cont) break;  // cancelled by the app
            }
            llama_batch nb = llama_batch_get_one(&tok, 1);
            if (llama_decode(ctx, nb) != 0) { error = "llama_decode failed while generating"; break; }
        }
    } while (false);

    llama_sampler_free(smpl);
    llama_free(ctx);
    if (!error.empty()) { throw_rt(env, error.c_str()); return -1; }
    return generated;
}
