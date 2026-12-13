package dev.tapline

import android.content.Context
import android.content.SharedPreferences
import android.view.inputmethod.EditorInfo
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.net.URL
import java.security.KeyStore
import java.security.PrivateKey
import java.security.spec.MGF1ParameterSpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.net.ssl.HttpsURLConnection

internal const val REVIEW_ENABLED = "review_enabled"
internal const val REVIEW_SECRET = "review_secret"
internal const val REVIEW_ALIAS = "thinkum.review"
internal const val REVIEW_STATUS = "review_status"

internal fun remoteAllowed(info: EditorInfo, prefs: SharedPreferences): Boolean {
    val mode = Mode.from(info.inputType, info.imeOptions)
    return mode.words && !mode.private && prefs.getBoolean(REVIEW_ENABLED, false) && prefs.contains(REVIEW_SECRET)
}

internal fun phoneKeys(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

internal fun decryptReviewKey(encrypted: String): String {
    val key = phoneKeys().getKey(REVIEW_ALIAS, null) as PrivateKey
    val cipher = Cipher.getInstance("RSA/ECB/OAEPPadding")
    val options = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT)
    cipher.init(Cipher.DECRYPT_MODE, key, options)
    val bytes = cipher.doFinal(Base64.getUrlDecoder().decode(encrypted))
    return try {
        bytes.decodeToString()
    } finally {
        bytes.fill(0)
    }
}

internal fun Context.removeReviewKey() {
    settings.edit().remove(REVIEW_SECRET).remove(REVIEW_ENABLED).remove(REVIEW_STATUS).apply()
    phoneKeys().deleteEntry(REVIEW_ALIAS)
}

internal suspend fun Context.reviewOnline(rows: List<List<SwipeMatch>>): List<Int> {
    val body = ReviewRequest.body(rows).toByteArray()
    val token = decryptReviewKey(checkNotNull(settings.getString(REVIEW_SECRET, null)))
    val connection = URL("https://api.openai.com/v1/responses").openConnection() as HttpsURLConnection
    try {
        connection.apply {
            requestMethod = "POST"
            connectTimeout = 4000
            readTimeout = 10000
            instanceFollowRedirects = false
            useCaches = false
            doOutput = true
            setFixedLengthStreamingMode(body.size)
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json")
        }
        currentCoroutineContext().ensureActive()
        check(settings.getBoolean(REVIEW_ENABLED, false))
        connection.outputStream.use {
            currentCoroutineContext().ensureActive()
            it.write(body)
        }
        val code = connection.responseCode
        if (code != 200) throw ReviewFailure(code)
        val text = connection.inputStream.bufferedReader().use { it.readText() }
        return ReviewRequest.read(text, rows)
    } finally {
        connection.disconnect()
    }
}

internal class ReviewFailure(val status: Int) : Exception()
