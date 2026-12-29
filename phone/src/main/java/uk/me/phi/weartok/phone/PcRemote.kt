package uk.me.phi.weartok.phone

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.text.InputType
import android.view.View
import android.widget.EditText
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import java.net.Proxy
import java.net.URL
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread
import org.json.JSONObject

/** Only a QR code or pasted link from the desktop app can select a private LAN endpoint. */
internal class PcPairing(val host: String, val pin: String, val code: String) {
    companion object {
        private val ipv4 = Regex("""(?:[0-9]{1,3}\.){3}[0-9]{1,3}""")
        private val digest = Regex("[0-9a-f]{64}")
        private val pairingCode = Regex("[0-9a-f]{32}")
        private val keys = setOf("next", "previous", "toggle", "volume-up", "volume-down")
        fun accepts(key: String) = key in keys
        fun validToken(value: String) = digest.matches(value)

        fun parse(raw: String): PcPairing? {
            val prefix = "weartok://remote?"
            val input = raw.trim()
            if (!input.startsWith(prefix) || input.length > 256) return null
            val parts = input.removePrefix(prefix).split('&')
            if (parts.size != 4) return null
            val args = parts.associate { it.substringBefore('=') to it.substringAfter('=', "") }
            val host = args["host"] ?: return null
            val pin = args["pin"] ?: return null
            val code = args["code"] ?: return null
            if (args["port"] != "18764" || !ipv4.matches(host) || !digest.matches(pin) ||
                !pairingCode.matches(code)) return null
            val octets = host.split('.').map { it.toInt() }
            if (octets.any { it > 255 } || octets.joinToString(".") != host) return null
            val (a, b) = octets
            if (a != 10 && !(a == 172 && b in 16..31) && !(a == 192 && b == 168)) return null
            return PcPairing(host, pin, code)
        }
    }
}

object PcRemote {
    private const val alias = "weartok.pc"
    private const val store = "AndroidKeyStore"
    private fun prefs(context: Context) = context.getSharedPreferences(alias, Context.MODE_PRIVATE)

    fun setup(activity: Activity) {
        val input = EditText(activity).apply {
            hint = "Paste the PC pairing link"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            isSaveEnabled = false
            setSingleLine()
        }
        val saved = prefs(activity).getString("host", null)
        val intro = saved?.let { "Saved PC " + it + ". " }.orEmpty() +
            "Start the PC remote on the same Wi-Fi. Scan its QR code or paste its pairing link here."
        val dialog = AlertDialog.Builder(activity)
            .setTitle("PC remote")
            .setMessage(intro)
            .setView(input)
            .setNeutralButton("Scan QR", null)
            .setPositiveButton("Pair", null)
            .setNegativeButton(if (saved == null) "Cancel" else "Forget PC") { _, _ ->
                if (saved != null) prefs(activity).edit().clear().apply()
            }.show()
        val stopped = AtomicBoolean()
        dialog.setOnDismissListener { stopped.set(true) }
        val scan = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
        val pair = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        fun begin(raw: String) {
            if (!dialog.isShowing || !pair.isEnabled) return
            val target = PcPairing.parse(raw)
            if (target == null) {
                dialog.setMessage("Use the pairing link from WearTok on a private network.")
                return
            }
            pair.isEnabled = false
            scan.isEnabled = false
            input.text.clear()
            input.visibility = View.GONE
            dialog.setMessage("Approve pairing on the PC at " + target.host + ".")
            thread(name = "pc-pair") {
                val result = runCatching { pairWithPc(target, stopped) }.getOrNull()
                activity.runOnUiThread {
                    if (stopped.get() || activity.isDestroyed || activity.isFinishing || !dialog.isShowing) {
                        return@runOnUiThread
                    }
                    if (result != null) {
                        prefs(activity).edit().putString("host", target.host)
                            .putString("session", result).apply()
                        dialog.dismiss()
                        AlertDialog.Builder(activity).setTitle("PC paired")
                            .setMessage("Remote controls are ready while the PC server is running.")
                            .setPositiveButton("Done", null).show()
                    } else {
                        dialog.setMessage("Pairing failed. Check Wi-Fi, restart PC pairing and scan the new code.")
                        input.visibility = View.VISIBLE
                        pair.isEnabled = true
                        scan.isEnabled = true
                    }
                }
            }
        }
        pair.setOnClickListener { begin(input.text.toString()) }
        scan.setOnClickListener {
            GmsBarcodeScanning.getClient(activity).startScan()
                .addOnSuccessListener { begin(it.rawValue.orEmpty()) }
                .addOnFailureListener {
                    if (dialog.isShowing) dialog.setMessage("Scanner unavailable. Paste the PC pairing link.")
                }
        }
    }

    private fun pairWithPc(target: PcPairing, stopped: AtomicBoolean): String? {
        val deadline = System.nanoTime() + 180_000_000_000L
        while (!stopped.get() && System.nanoTime() < deadline) {
            val response = post(target.host, target.pin, "/pair", target.code)
            when (response.first) {
                202 -> Thread.sleep(2_000)
                200 -> {
                    val token = JSONObject(response.second).getString("token")
                    if (!PcPairing.validToken(token)) return null
                    return seal(target.host, target.pin + token)
                }
                else -> return null
            }
        }
        return null
    }

    /** Blocking. A command can select only one of the five local media actions. */
    fun send(context: Context, command: String): Boolean {
        if (!PcPairing.accepts(command)) return false
        return runCatching {
            val state = prefs(context).all
            val host = state["host"] as? String ?: return false
            val session = state["session"] as? String ?: return false
            val clear = open(host, session)
            val pin = clear.take(64)
            val token = clear.drop(64)
            if (!PcPairing.validToken(pin) || !PcPairing.validToken(token)) return false
            post(host, pin, "/key/" + command, token).first == 204
        }.getOrDefault(false)
    }

    private fun post(host: String, pin: String, path: String, bearer: String): Pair<Int, String> {
        val tls = SSLContext.getInstance("TLS")
        tls.init(null, arrayOf(PinnedCertificate(pin)), null)
        val http = URL("https://" + host + ":18764" + path)
            .openConnection(Proxy.NO_PROXY) as HttpsURLConnection
        try {
            // The QR pin applies to this connection only. Keep normal IP hostname verification.
            http.sslSocketFactory = tls.socketFactory
            http.instanceFollowRedirects = false
            http.useCaches = false
            http.connectTimeout = 4_000
            http.readTimeout = 5_000
            http.requestMethod = "POST"
            http.setRequestProperty("Authorization", "Bearer " + bearer)
            http.doOutput = true
            http.setFixedLengthStreamingMode(0)
            http.outputStream.close()
            val status = http.responseCode
            val body = if (status == 200 && path == "/pair") {
                http.inputStream.bufferedReader().use { reader ->
                    val data = CharArray(1024)
                    var size = 0
                    while (size < data.size) {
                        val count = reader.read(data, size, data.size - size)
                        if (count < 0) break
                        size += count
                    }
                    require(size < data.size)
                    String(data, 0, size)
                }
            } else ""
            return status to body
        } finally {
            http.disconnect()
        }
    }

    private class PinnedCertificate(pin: String) : X509TrustManager {
        private val expected = pin.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) {
            throw CertificateException("Client certificates unavailable")
        }
        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
            val cert = chain.firstOrNull() ?: throw CertificateException("Missing PC certificate")
            cert.checkValidity()
            val actual = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
            if (!MessageDigest.isEqual(expected, actual)) throw CertificateException("Different PC certificate")
        }
    }

    @Synchronized private fun deviceKey(): SecretKey {
        val keyStore = KeyStore.getInstance(store).apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, store).apply { init(spec) }.generateKey()
    }

    private fun seal(host: String, data: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deviceKey())
        cipher.updateAAD(host.toByteArray())
        return Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(data.toByteArray()))
    }

    private fun open(host: String, data: String): String {
        val bytes = Base64.getDecoder().decode(data)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, deviceKey(), GCMParameterSpec(128, bytes, 0, 12))
        cipher.updateAAD(host.toByteArray())
        return String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
    }
}
