package app.brain2.core.ai.engine

/** The native bridge to llama.cpp's server, run inside an engine process (see app/src/main/cpp/server_bridge.cpp). */
internal object ServerBridge {
    init {
        System.loadLibrary("server_bridge")
    }

    /**
     * Runs llama.cpp's server with [args] (as on its command line, without the program name), writing its output to
     * [logPath]. Blocks until the server stops: call it on a thread of its own.
     *
     * @return The server's exit code; -100 if its library couldn't be opened, -101 if its entry point wasn't found.
     */
    @JvmStatic external fun run(args: Array<String>, logPath: String): Int
}
