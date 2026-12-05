package br.com.finanzy.notifications

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONObject
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.concurrent.thread
import kotlin.math.abs

class BankNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        if (SessionStore.consent(this)) flushPending()
    }

    private fun flushPending() = flushPending(this)

    companion object {
        fun flushPending(context: android.content.Context) {
            thread {
                val queue = SessionStore.pending(context)
                for (i in 0 until queue.length()) {
                    val item = queue.optJSONObject(i) ?: continue
                    val key = item.optString("fingerprint")
                    if (SupabaseApi.sendTransaction(context, item)) SessionStore.removePending(context, key) else break
                }
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!SessionStore.consent(this)) return
        val userId = SessionStore.userId(this) ?: return
        if (SessionStore.access(this).isNullOrBlank()) return
        val extras = sbn.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val body = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val combined = "$title $body".trim()
        if (combined.length < 4 || looksSensitiveCode(combined)) return
        val allowed = SessionStore.packages(this).split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (allowed.isNotEmpty() && sbn.packageName !in allowed) return
        val parsed = parseTransaction(combined) ?: return
        val key = sha256("${sbn.packageName}|${sbn.key}|$combined")
        val payload = JSONObject()
            .put("user_id", userId)
            .put("fingerprint", key)
            .put("institution", sbn.packageName)
            .put("occurred_at", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date()))
            .put("description", parsed.first.take(180))
            .put("amount", parsed.second)
            .put("transaction_type", parsed.third)
            .put("status", "pending")
        thread { if (!SupabaseApi.sendTransaction(this, payload)) SessionStore.enqueue(this, payload) }
    }

    private fun looksSensitiveCode(text: String): Boolean {
        val t = text.lowercase(Locale.ROOT)
        return listOf(
            "código de segurança", "codigo de seguranca", "token", "senha",
            "confirme sua identidade", "código de verificação", "codigo de verificacao", "otp"
        ).any { t.contains(it) }
    }

    private fun parseTransaction(text: String): Triple<String, Double, String>? {
        val lower = text.lowercase(Locale.ROOT)
        val money = Regex("(?i)(?:R\\$\\s*)?([0-9]{1,3}(?:\\.[0-9]{3})*,[0-9]{2}|[0-9]+,[0-9]{2})").find(text) ?: return null
        val amount = money.groupValues[1].replace(".", "").replace(",", ".").toDoubleOrNull() ?: return null
        if (amount <= 0.0) return null
        val incomeWords = listOf("recebeu", "recebido", "recebida", "crédito recebido", "credito recebido", "depósito", "deposito", "transferência recebida", "transferencia recebida", "pix recebido", "salário", "salario")
        val expenseWords = listOf("compra", "comprou", "pagamento", "pago", "débito", "debito", "pix enviado", "transferência enviada", "transferencia enviada", "saque", "fatura")
        val type = when {
            incomeWords.any { lower.contains(it) } -> "entrada"
            expenseWords.any { lower.contains(it) } -> "saida"
            else -> return null
        }
        val description = text.replace(money.value, "").replace(Regex("\\s+"), " ").trim().ifBlank { "Movimentação bancária" }
        return Triple(description, abs(amount), type)
    }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
}
