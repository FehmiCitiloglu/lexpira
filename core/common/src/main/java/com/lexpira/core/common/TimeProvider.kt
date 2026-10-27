package com.lexpira.core.common

/** Injectable time source so cache/usage timestamps are deterministic in tests. */
interface TimeProvider {
    /** Milliseconds since the Unix epoch. */
    fun nowMillis(): Long
}

class SystemTimeProvider @javax.inject.Inject constructor() : TimeProvider {
    override fun nowMillis(): Long = System.currentTimeMillis()
}