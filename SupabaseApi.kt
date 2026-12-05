package br.com.finanzy.notifications

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

object SupabaseApi {
    const val BASE_URL = "https://qyjjnleuwuenbgifhilr.supabase.co"
    const val PUBLIC_KEY = "sb_publishable_urYukSHDLeT1ywyb4foFuA_FUAcqi7c"
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    fun signIn(email: String, password: String): JSONObject {
        val body = JSONObject().put("email", email.trim()).put("password", password)
        val request = Request.Builder()
            .url("$BASE_URL/auth/v1/token?grant_type=password")
            .header("apikey", PUBLIC_KEY)
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody(jsonType)).build()
        return execute(request)
    }

    fun refresh(refreshToken: String): JSONObject {
        val body = JSONObject().put("refresh_token", refreshToken)
        val request = Request.Builder()
            .url("$BASE_URL/auth/v1/token?grant_type=refresh_token")
            .header("apikey", PUBLIC_KEY)
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody(jsonType)).build()
        return execute(request)
    }

    fun sendTransaction(context: Context, payload: JSONObject): Boolean {
        var token = SessionStore.access(context) ?: return false
        var response = postTransaction(token, payload)
        if (response == 401) {
            val refreshToken = SessionStore.refresh(context) ?: return false
            val renewed = try { refresh(refreshToken) } catch (_: Exception) { return false }
            token = renewed.optString("access_token")
            if (token.isBlank()) return false
            val user = renewed.optJSONObject("user")
            val userId = SessionStore.userId(context) ?: user?.optString("id").orEmpty()
            if (userId.isBlank()) return false
            SessionStore.save(context, token, renewed.optString("refresh_token", refreshToken), userId)
            response = postTransaction(token, payload)
        }
        return response in 200..299
    }

    private fun postTransaction(token: String, payload: JSONObject): Int {
        val request = Request.Builder()
            .url("$BASE_URL/rest/v1/bank_notification_transactions?on_conflict=user_id,fingerprint")
            .header("apikey", PUBLIC_KEY)
            .header("Authorization", "Bearer $token")
            .header("Prefer", "resolution=ignore-duplicates,return=minimal")
            .post("[${payload}]".toRequestBody(jsonType)).build()
        return try { client.newCall(request).execute().use { it.code } } catch (_: IOException) { 0 }
    }

    private fun execute(request: Request): JSONObject {
        client.newCall(request).execute().use { response ->
            val responseText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = try {
                    val json = JSONObject(responseText)
                    json.optString("msg").ifBlank { json.optString("message") }
                        .ifBlank { json.optString("error_description") }
                        .ifBlank { json.optString("error") }
                        .ifBlank { responseText }
                } catch (_: Exception) { responseText }
                throw IOException("Supabase respondeu ${response.code}: ${detail.ifBlank { "sem detalhes" }}")
            }
            return if (responseText.isBlank()) JSONObject() else JSONObject(responseText)
        }
    }
}
