package uk.edge.donations.core.time

interface TimeProvider {
    fun now(): Long
}

class DefaultTimeProvider : TimeProvider {
    override fun now(): Long = System.currentTimeMillis()
}
