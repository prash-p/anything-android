package io.github.prashp.anything

/** Do it, and let a failure pass: there is nobody to tell, and nothing to do about it. */
inline fun quietly(block: () -> Unit) {
    try {
        block()
    } catch (_: RuntimeException) {
    }
}
