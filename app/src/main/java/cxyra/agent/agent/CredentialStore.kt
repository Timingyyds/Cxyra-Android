package cxyra.agent.agent

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object CredentialStore {
    data class Credential(
        val id: String,
        val origin: String,
        val username: String,
        val password: String,
        val updatedAt: Long,
    )

    private const val PREFS = "browser_credentials"
    private const val KEY = "items"
    private const val ALIAS = "cxyra_browser_credentials_v1"

    @Volatile private var appCtx: Context? = null

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
    }

    fun save(origin: String, username: String, password: String) {
        val ctx = appCtx ?: return
        val normalized = normalizeOrigin(origin)
        val id = sha256("$normalized\u0000$username").take(24)
        val items = readItems(ctx)
        val entry = JSONObject()
            .put("id", id)
            .put("origin", normalized)
            .put("username", username)
            .put("password", encrypt(password))
            .put("updatedAt", System.currentTimeMillis())
        var replaced = false
        for (i in 0 until items.length()) {
            if (items.getJSONObject(i).optString("id") == id) {
                items.put(i, entry)
                replaced = true
                break
            }
        }
        if (!replaced) items.put(entry)
        writeItems(ctx, items)
    }

    fun list(origin: String? = null): List<Credential> {
        val ctx = appCtx ?: return emptyList()
        val normalized = origin?.let { normalizeOrigin(it) }
        val items = readItems(ctx)
        val out = ArrayList<Credential>()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val itemOrigin = item.optString("origin")
            if (normalized != null && itemOrigin != normalized) continue
            val password = runCatching { decrypt(item.optString("password")) }.getOrNull() ?: continue
            out.add(
                Credential(
                    id = item.optString("id"),
                    origin = itemOrigin,
                    username = item.optString("username"),
                    password = password,
                    updatedAt = item.optLong("updatedAt", 0L),
                )
            )
        }
        return out.sortedByDescending { it.updatedAt }
    }

    fun usernames(origin: String): List<String> = list(origin).map { it.username }

    fun find(origin: String): Credential? = list(origin).firstOrNull()

    fun delete(origin: String, username: String? = null) {
        val ctx = appCtx ?: return
        val normalized = normalizeOrigin(origin)
        val items = readItems(ctx)
        val kept = JSONArray()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            if (item.optString("origin") == normalized && (username == null || item.optString("username") == username)) {
                continue
            }
            kept.put(item)
        }
        writeItems(ctx, kept)
    }

    private fun normalizeOrigin(origin: String): String = runCatching {
        val raw = if (origin.contains("://")) origin else "https://$origin"
        val uri = java.net.URI(raw)
        val scheme = uri.scheme?.lowercase() ?: "https"
        val host = uri.host ?: raw
        val port = if (uri.port > 0) ":${uri.port}" else ""
        "$scheme://$host$port"
    }.getOrDefault(origin)

    private fun readItems(ctx: Context): JSONArray = runCatching {
        JSONArray(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]"))
    }.getOrDefault(JSONArray())

    private fun writeItems(ctx: Context, items: JSONArray) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, items.toString()).apply()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        return Base64.encodeToString(iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val bytes = Base64.decode(encoded, Base64.DEFAULT)
        val iv = bytes.copyOfRange(0, 12)
        val data = bytes.copyOfRange(12, bytes.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(data), Charsets.UTF_8)
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return generator.generateKey()
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}