package com.audioh.app

class ConnectionManager {
    private var lastSequence: Long = -1

    fun isDuplicate(seq: Long): Boolean {
        if (seq == lastSequence) return true
        lastSequence = seq
        return false
    }

    fun reset() {
        lastSequence = -1
    }
}
