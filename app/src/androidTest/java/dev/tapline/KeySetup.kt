package dev.tapline

import android.os.Bundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import java.security.KeyPairGenerator
import java.util.Base64

class KeySetup {
    @Test fun provision() {
        val args = InstrumentationRegistry.getArguments()
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        fun report(text: String) = inst.sendStatus(2, Bundle().apply { putString("stream", "\n$text\n") })
        when (args.getString("operation")) {
            "public" -> {
                val keys = phoneKeys()
                val publicKey = keys.getCertificate(REVIEW_ALIAS)?.publicKey ?: run {
                    val spec = KeyGenParameterSpec.Builder(REVIEW_ALIAS, KeyProperties.PURPOSE_DECRYPT)
                        .setKeySize(2048)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
                        .setDigests(KeyProperties.DIGEST_SHA256)
                        .setUnlockedDeviceRequired(true)
                        .build()
                    KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore").run {
                        initialize(spec)
                        generateKeyPair().public
                    }
                }
                report("THINKUM_PUBLIC=" + Base64.getEncoder().encodeToString(publicKey.encoded))
            }
            "install" -> {
                val encrypted = checkNotNull(args.getString("wrapped"))
                require(decryptReviewKey(encrypted).matches(Regex("sk-[a-zA-Z0-9_.-]+")))
                check(context.settings.edit().putString(REVIEW_SECRET, encrypted)
                    .putBoolean(REVIEW_ENABLED, args.getString("enable") == "yes")
                    .remove(REVIEW_STATUS).commit())
                report("THINKUM_INSTALLED")
            }
        }
    }
}
