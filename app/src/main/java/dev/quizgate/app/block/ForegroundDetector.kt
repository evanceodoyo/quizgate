package dev.quizgate.app.block

/** Emits the package name now in front. Only one detector runs at a time. */
interface ForegroundDetector {
    val kind: Kind

    fun start(onForeground: (packageName: String) -> Unit)

    fun stop()

    enum class Kind { ACCESSIBILITY, USAGE_STATS }
}
