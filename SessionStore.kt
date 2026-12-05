package br.com.finanzy.notifications

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject

object SessionStore {
    private fun prefs(context: Context) = EncryptedSharedPreferences.create(
        context,
        "finanzy_secure_session",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun save(context: Context, access: String, refresh: String, userId: String) {
        prefs(context).edit().putString("access", access).putString("refresh", refresh)
            .putString("user_id", userId).apply()
    }
    fun access(context: Context) = prefs(context).getString("access", null)
    fun refresh(context: Context) = prefs(context).getString("refresh", null)
    fun userId(context: Context) = prefs(context).getString("user_id", null)
    fun clear(context: Context) = prefs(context).edit().remove("access").remove("refresh")
        .remove("user_id").remove("consent").apply()

    fun consent(context: Context) = prefs(context).getBoolean("consent", false)
    fun setConsent(context: Context, value: Boolean) = prefs(context).edit().putBoolean("consent", value).apply()

    @Synchronized fun enqueue(context: Context, payload: JSONObject) {
        val list = pending(context)
        val key = payload.optString("fingerprint")
        if (key.isBlank()) return
        if ((0 until list.length()).any { list.optJSONObject(it)?.optString("fingerprint") == key }) return
        list.put(payload)
        prefs(context).edit().putString("pending", list.toString()).apply()
    }
    fun pending(context: Context): JSONArray = try {
        JSONArray(prefs(context).getString("pending", "[]"))
    } catch (_: Exception) { JSONArray() }

    @Synchronized fun removePending(context: Context, key: String) {
        val old = pending(context)
        val next = JSONArray()
        for (i in 0 until old.length()) {
            val item = old.optJSONObject(i)
            if (item != null && item.optString("fingerprint") != key) next.put(item)
        }
        prefs(context).edit().putString("pending", next.toString()).apply()
    }
    fun packages(context: Context) = prefs(context).getString("packages", "") ?: ""
    fun setPackages(context: Context, value: String) = prefs(context).edit().putString("packages", value).apply()
}
