package com.audioh.app

import android.content.Context
import android.util.Base64

/**
 * Trust-on-first-use pin for the PC identity key.
 *
 * The first valid offer is pinned. Later offers must present the same identity,
 * which turns a passive encrypted link into one that also detects a different
 * PC trying to impersonate the paired one.
 */
object TrustStore {
    private const val PREFS = "AudioH_Prefs"
    private const val KEY_IDENTITY = "pinned_pc_identity"

    fun pinned(context: Context): ByteArray? {
        val encoded = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_IDENTITY, null) ?: return null
        return try {
            Base64.decode(encoded, Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        }
    }

    fun pin(context: Context, identity: ByteArray) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_IDENTITY, Base64.encodeToString(identity, Base64.NO_WRAP))
            .apply()
    }

    fun forget(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_IDENTITY)
            .apply()
    }

    fun fingerprint(identity: ByteArray?): String? {
        if (identity == null || identity.size < 65) return null
        // Short, human-readable SHA-256 fingerprint of the public point.
        return try {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            val hash = digest.digest(identity)
            hash.take(4).joinToString(":") { String.format("%02X", it.toInt() and 0xFF) }
        } catch (_: Exception) {
            null
        }
    }
}
