package com.andrerinas.openheadunit.tabruta

/** All events are serialized on Main. No timer for a parked tablet. */
internal enum class ChargePhase {
    OFF, POWERED, GRACE, PARKED, UNLOCK;

    val waiting get() = this == PARKED || this == UNLOCK

    /**
     * A sticky battery broadcast is also delivered at registration and on every
     * level change. Only physical edges can wake or lock the tablet. An unknown
     * power source is never proof that the cable was pulled.
     */
    fun sample(plugged: Boolean?, secureLock: Boolean, alreadyParked: Boolean = false): ChargePhase {
        if (plugged == null) return this
        if (!plugged) return when (this) {
            OFF -> if (alreadyParked) PARKED else GRACE
            PARKED, UNLOCK -> PARKED
            else -> GRACE
        }
        // Locking the display in the middle of a drive is not a new ignition.
        if (this == POWERED || this == GRACE) return POWERED
        return if (secureLock) UNLOCK else POWERED
    }

    fun confirmLoss(plugged: Boolean?): ChargePhase = when {
        this != GRACE -> this
        plugged == false -> PARKED
        else -> POWERED
    }

    companion object {
        const val GRACE_SECONDS = 3
        const val GRACE_MS = GRACE_SECONDS * 1_000L
    }
}
