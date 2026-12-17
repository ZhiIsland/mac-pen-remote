package io.nekohasekai.screensharing.helper

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

private const val FORMAT = Base64.NO_WRAP or Base64.NO_PADDING or Base64.URL_SAFE
private const val MAX_FRAME = 24 * 1024 * 1024
internal const val MAX_FILE = 16 * 1024 * 1024

/** Each pairing pins one exact server certificate. No public CA fallback. */
private class PinnedTrust(private val pin: ByteArray) : X509TrustManager {
    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String): Unit =
        throw CertificateException("Client certificates unsupported")

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
        val certificate = chain.firstOrNull() ?: throw CertificateException()
        certificate.checkValidity()
        val fingerprint = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
        if (!MessageDigest.isEqual(fingerprint, pin)) throw CertificateException("Mac Helper certificate changed")
    }
}

internal class HelperConnection(val host: String, val code: String) {
    private val parts = code.split('.')
    init {
        require(host.isNotBlank() && host.length <= 255) { "请输入有效的 Mac 地址" }
        require(code.matches(Regex("mpr1[.][A-Za-z0-9_-]{43}[.][A-Za-z0-9_-]{32}"))) { "配对码格式不正确，请输入完整的 mpr1. 配对码" }
    }

    private val tls = SSLContext.getInstance("TLS").apply {
        init(null, arrayOf(PinnedTrust(Base64.decode(parts[1], FORMAT))), null)
    }

    suspend fun call(action: String, args: JSONObject = JSONObject()): JSONObject = withContext(Dispatchers.IO) {
        val token = parts[2].toByteArray()
        val data = args.put("action", action).toString().toByteArray()
        require(data.size <= MAX_FRAME)
        Socket().use { transport ->
            transport.connect(InetSocketAddress(host, 57682), 5000)
            transport.soTimeout = if (action == "status") 4000 else 35000
            (tls.socketFactory.createSocket(transport, host, 57682, true) as SSLSocket).use { socket ->
                socket.enabledProtocols = socket.supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }.toTypedArray()
                socket.startHandshake()
                val output = DataOutputStream(socket.outputStream.buffered())
                output.writeInt(token.size)
                output.write(token)
                output.writeInt(data.size)
                output.write(data)
                output.flush()
                val input = DataInputStream(socket.inputStream.buffered())
                val length = input.readInt()
                require(length in 1..MAX_FRAME)
                val reply = ByteArray(length)
                input.readFully(reply)
                val result = JSONObject(String(reply, Charsets.UTF_8))
                if (result.has("error")) error(result.getString("error"))
                result
            }
        }
    }
}

/** Associated data prevents copying one machine's credentials to a different connection. */
internal class PairingStore(context: Context, private val machine: String) {
    private val prefs = context.applicationContext.getSharedPreferences("mac-helper-v1", Context.MODE_PRIVATE)

    private fun key(): SecretKey = synchronized(PairingStore::class.java) {
        val name = "mac-pen-helper-v1"
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keys.getKey(name, null) as? SecretKey) ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(name, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
        }.generateKey()
    }

    fun save(connection: HelperConnection, autoKeyboard: Boolean) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(machine.toByteArray())
        val data = JSONObject().put("host", connection.host).put("code", connection.code).put("auto", autoKeyboard)
        val encrypted = cipher.iv + cipher.doFinal(data.toString().toByteArray())
        check(prefs.edit().putString(machine, Base64.encodeToString(encrypted, FORMAT)).commit())
    }

    fun load(): Pair<HelperConnection, Boolean>? {
        val stored = prefs.getString(machine, null) ?: return null
        val bytes = Base64.decode(stored, FORMAT)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        cipher.updateAAD(machine.toByteArray())
        val json = JSONObject(String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8))
        return HelperConnection(json.getString("host"), json.getString("code")) to json.getBoolean("auto")
    }

    fun forget() = prefs.edit().remove(machine).apply()
}
