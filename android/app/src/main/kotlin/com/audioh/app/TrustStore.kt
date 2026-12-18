package com.audioh.app

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale

/**
 * Trust-on-first-use history for PC identities.
 *
 * Every PC the user accepts is kept in a compatibility history with its
 * fingerprint, last IP and last connection time. The most recently used PC is
 * the "habitual" one. When an offer carries an identity that is not in the
 * history, the service asks the user before trusting it instead of rejecting
 * it outright. The old single-pin preference is migrated into the history on
 * first access.
 */
object TrustStore {
    private const val PREFS = "AudioH_Prefs"
    private const val KEY_IDENTITY = "pinned_pc_identity"
    private const val KEY_DEVICES = "trusted_pc_devices"

    data class TrustedDevice(
        val identity: String,
        val fingerprint: String,
        val lastSeen: Long,
        val lastIp: String?,
        val connections: Int
    ) {
        fun identityBytes(): ByteArray? = try {
            Base64.decode(identity, Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        }
    }

    fun key(identity: ByteArray): String =
        Base64.encodeToString(identity, Base64.NO_WRAP)

    @Synchronized
    fun devices(context: Context): List<TrustedDevice> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val list = loadLocked(prefs)
        return list.sortedWith(
            compareByDescending<TrustedDevice> { it.lastSeen }.thenBy { it.fingerprint }
        )
    }

    @Synchronized
    fun isTrusted(context: Context, identity: ByteArray): Boolean {
        val encoded = key(identity)
        return loadLocked(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
            .any { it.identity == encoded }
    }

    @Synchronized
    fun remember(context: Context, identity: ByteArray, ip: String?) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val encoded = key(identity)
        val list = loadLocked(prefs).toMutableList()
        val now = System.currentTimeMillis()
        val index = list.indexOfFirst { it.identity == encoded }
        if (index >= 0) {
            val old = list[index]
            list[index] = old.copy(
                fingerprint = fingerprint(identity) ?: old.fingerprint,
                lastSeen = now,
                lastIp = ip ?: old.lastIp,
                connections = old.connections + 1
            )
        } else {
            list.add(
                TrustedDevice(
                    identity = encoded,
                    fingerprint = fingerprint(identity) ?: "—",
                    lastSeen = now,
                    lastIp = ip,
                    connections = 1
                )
            )
        }
        saveLocked(prefs, list)
    }

    @Synchronized
    fun pin(context: Context, identity: ByteArray) = remember(context, identity, null)

    @Synchronized
    fun pinned(context: Context): ByteArray? = devices(context).firstOrNull()?.identityBytes()

    @Synchronized
    fun forgetDevice(context: Context, identityKey: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val remaining = loadLocked(prefs).filterNot { it.identity == identityKey }
        saveLocked(prefs, remaining)
    }

    @Synchronized
    fun forget(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_DEVICES)
            .remove(KEY_IDENTITY)
            .apply()
    }

    fun fingerprint(identity: ByteArray?): String? {
        if (identity == null || identity.size < 65) return null
        // Short, human-readable SHA-256 fingerprint of the public point.
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            val hash = digest.digest(identity)
            hash.take(4).joinToString(":") { String.format(Locale.US, "%02X", it.toInt() and 0xFF) }
        } catch (_: Exception) {
            null
        }
    }

    private fun loadLocked(prefs: SharedPreferences): List<TrustedDevice> {
        val raw = prefs.getString(KEY_DEVICES, null)
        val parsed = mutableListOf<TrustedDevice>()
        if (!raw.isNullOrBlank()) {
            try {
                val array = JSONArray(raw)
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val identity = obj.optString("identity", "")
                    if (identity.isEmpty()) continue
                    val bytes = try {
                        Base64.decode(identity, Base64.NO_WRAP)
                    } catch (_: Exception) {
                        null
                    }
                    val storedFingerprint = obj.optString("fingerprint", "")
                    parsed.add(
                        TrustedDevice(
                            identity = identity,
                            fingerprint = storedFingerprint.ifEmpty { fingerprint(bytes) ?: "—" },
                            lastSeen = obj.optLong("lastSeen", 0L),
                            lastIp = obj.optString("lastIp", "").takeIf { it.isNotEmpty() },
                            connections = obj.optInt("connections", 1).coerceAtLeast(1)
                        )
                    )
                }
            } catch (_: Exception) {
                // Corrupt history: fall through to legacy migration / empty.
            }
        }
        if (parsed.isEmpty()) {
            val legacy = prefs.getString(KEY_IDENTITY, null)
            if (!legacy.isNullOrBlank()) {
                val bytes = try {
                    Base64.decode(legacy, Base64.NO_WRAP)
                } catch (_: Exception) {
                    null
                }
                if (bytes != null) {
                    parsed.add(
                        TrustedDevice(
                            identity = legacy,
                            fingerprint = fingerprint(bytes) ?: "—",
                            lastSeen = 0L,
                            lastIp = null,
                            connections = 1
                        )
                    )
                    saveLocked(prefs, parsed)
                    prefs.edit().remove(KEY_IDENTITY).apply()
                }
            }
        }
        return parsed
    }

    private fun saveLocked(prefs: SharedPreferences, devices: List<TrustedDevice>) {
        val array = JSONArray()
        devices.forEach { device ->
            array.put(JSONObject().apply {
                put("identity", device.identity)
                put("fingerprint", device.fingerprint)
                put("lastSeen", device.lastSeen)
                put("lastIp", device.lastIp ?: "")
                put("connections", device.connections)
            })
        }
        prefs.edit().putString(KEY_DEVICES, array.toString()).apply()
    }
}
