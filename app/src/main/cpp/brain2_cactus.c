// JNI bridge to the Cactus runtime (Needle 3): load a .cact once, set a tool set, complete a request.
// Calls are serialised on the Kotlin side (one model, one session at a time).
#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "cactus.h"

#define OUT_CAP (64 * 1024)
static unsigned char *g_weights = NULL;   // must outlive the engine: loaded once, never freed

static jstring str(JNIEnv *env, const char *s) { return (*env)->NewStringUTF(env, s ? s : ""); }

JNIEXPORT jint JNICALL Java_app_brain2_ai_Needle_nativeLoad(JNIEnv *env, jclass cls, jstring jpath) {
    if (g_weights) return 0;
    const char *path = (*env)->GetStringUTFChars(env, jpath, NULL);
    FILE *f = fopen(path, "rb");
    (*env)->ReleaseStringUTFChars(env, jpath, path);
    if (!f) return -1;
    fseek(f, 0, SEEK_END); long n = ftell(f); fseek(f, 0, SEEK_SET);
    unsigned char *buf = malloc((size_t) n);
    if (!buf) { fclose(f); return -2; }
    size_t got = fread(buf, 1, (size_t) n, f); fclose(f);
    if (got != (size_t) n) { free(buf); return -3; }
    int rc = cactus_load(buf, (unsigned long long) n);
    if (rc != 0) { free(buf); return rc; }
    g_weights = buf;
    return 0;
}

JNIEXPORT jint JNICALL Java_app_brain2_ai_Needle_nativeInit(JNIEnv *env, jclass cls, jstring jsys, jstring jtools) {
    const char *sys = (*env)->GetStringUTFChars(env, jsys, NULL);
    const char *tools = (*env)->GetStringUTFChars(env, jtools, NULL);
    int rc = cactus_init(sys, tools, NULL);
    (*env)->ReleaseStringUTFChars(env, jsys, sys);
    (*env)->ReleaseStringUTFChars(env, jtools, tools);
    return rc;
}

JNIEXPORT jstring JNICALL Java_app_brain2_ai_Needle_nativeComplete(JNIEnv *env, jclass cls, jstring jinput, jint maxTokens) {
    const char *input = (*env)->GetStringUTFChars(env, jinput, NULL);
    char *out = calloc(OUT_CAP, 1);
    cactus_reset();
    int rc = out ? cactus_complete(input, NULL, 0, maxTokens, out, OUT_CAP) : -1;
    (*env)->ReleaseStringUTFChars(env, jinput, input);
    jstring r = rc < 0 ? NULL : str(env, out);
    free(out);
    return r;
}

JNIEXPORT jstring JNICALL Java_app_brain2_ai_Needle_nativeLastError(JNIEnv *env, jclass cls) { return str(env, cactus_last_error()); }

JNIEXPORT void JNICALL Java_app_brain2_ai_Needle_nativeSetThreads(JNIEnv *env, jclass cls, jint n) { cactus_set_threads(n); }
