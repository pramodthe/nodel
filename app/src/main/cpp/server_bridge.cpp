// Runs llama.cpp's server inside one of Nodel's engine processes.
//
// llama.cpp's `llama-server` program is only a wrapper around one function of libllama-server-impl.so,
// `llama_server(argc, argv)`. Calling it here, inside an app process, lets the server load the vendor libraries the
// manifest declares (libcdsprpc.so for the NPU), which a separate program started by the app may not. The call
// blocks until the server stops, so Kotlin runs it on a thread of its own. The server's output (stdout and stderr)
// goes to `log_path`.
#include <jni.h>
#include <dlfcn.h>
#include <cstdio>
#include <string>
#include <vector>
#include <android/log.h>

#define TAG "Brain2Engine"

extern "C" JNIEXPORT jint JNICALL
Java_app_brain2_core_ai_engine_ServerBridge_run(JNIEnv *env, jclass, jobjectArray jargs, jstring jlog) {
    const char *log = env->GetStringUTFChars(jlog, nullptr);
    // The server writes to stdout and stderr, which an Android app doesn't show anywhere: send both to a file.
    if (!freopen(log, "w", stderr) || !freopen(log, "a", stdout)) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "can't open the log %s", log);
    }
    setvbuf(stderr, nullptr, _IOLBF, 0);
    setvbuf(stdout, nullptr, _IOLBF, 0);
    env->ReleaseStringUTFChars(jlog, log);

    void *lib = dlopen("libllama-server-impl.so", RTLD_NOW | RTLD_GLOBAL);
    if (!lib) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "dlopen: %s", dlerror());
        return -100;
    }
    using server_fn = int (*)(int, char **);
    auto server = reinterpret_cast<server_fn>(dlsym(lib, "_Z12llama_serveriPPc"));   // llama_server(int, char**)
    if (!server) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "dlsym: %s", dlerror());
        return -101;
    }

    // argv[0] is the program name, as main() would get it.
    std::vector<std::string> args{"llama-server"};
    for (jsize i = 0; i < env->GetArrayLength(jargs); i++) {
        auto s = static_cast<jstring>(env->GetObjectArrayElement(jargs, i));
        const char *c = env->GetStringUTFChars(s, nullptr);
        args.emplace_back(c);
        env->ReleaseStringUTFChars(s, c);
    }
    std::vector<char *> argv;
    for (auto &a: args) argv.push_back(a.data());
    argv.push_back(nullptr);

    int code = server(static_cast<int>(args.size()), argv.data());
    __android_log_print(ANDROID_LOG_INFO, TAG, "llama_server returned %d", code);
    return code;
}
