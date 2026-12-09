package tv.paperplane.castprobe

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.InputStream
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Principal
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.CertPathValidator
import java.security.cert.CertPathValidatorException
import java.security.cert.PKIXParameters
import java.security.cert.TrustAnchor
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import javax.net.ssl.SSLContext
import javax.net.ssl.X509KeyManager
import javax.security.auth.x500.X500Principal

internal object Wire {
    init { System.loadLibrary("paperplane_cast") }
    external fun unpack(frame: ByteArray): Array<ByteArray>?
    external fun pack(source: ByteArray, destination: ByteArray, namespace: ByteArray, payload: ByteArray, binary: Boolean): ByteArray?
}

internal class Identity {
    private val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private val tls = "paperplane-lab-tls-ec"
    private val device = "paperplane-lab-device"
    private fun cert(alias: String) = store.getCertificate(alias) as X509Certificate
    private fun key(alias: String) = store.getKey(alias, null) as PrivateKey

    init {
        for (alias in listOf(tls, device)) {
            val now = System.currentTimeMillis()
            if (store.containsAlias(alias) && cert(alias).notAfter.time > now + 60_000) continue
            val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                .setCertificateSubject(X500Principal("CN=$alias"))
                .setCertificateNotBefore(Date(now - 60_000))
                .setCertificateNotAfter(Date(now + if (alias == tls) 86_400_000L else 365L * 86_400_000))
            val algorithm = if (alias == tls) {
                spec.setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests("NONE", "SHA-256", "SHA-384", "SHA-512")
                "EC"
            } else {
                spec.setKeySize(2048).setDigests("SHA-1", "SHA-256")
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                "RSA"
            }
            KeyPairGenerator.getInstance(algorithm, "AndroidKeyStore").apply { initialize(spec.build()) }.generateKeyPair()
        }
    }

    // Local diagnostic using the same leaf that respond() puts on the wire.
    fun checkDeviceIdentity(rootPem: InputStream, intermediatePem: InputStream) {
        val factory = CertificateFactory.getInstance("X.509")
        val root = factory.generateCertificate(rootPem) as X509Certificate
        val intermediate = factory.generateCertificate(intermediatePem) as X509Certificate
        root.checkValidity()
        intermediate.checkValidity()
        intermediate.verify(root.publicKey)
        val leaf = cert(device)
        val path = factory.generateCertPath(listOf(leaf, intermediate))
        val trust = PKIXParameters(setOf(TrustAnchor(root, null))).apply {
            // Check signatures and issuer linkage offline.
            isRevocationEnabled = false
        }
        val outcome = try {
            CertPathValidator.getInstance("PKIX").validate(path, trust)
            "valid"
        } catch (e: CertPathValidatorException) {
            "unverified reason=${e.reason}"
        }
        event("LOCAL DeviceAuth intermediate=${intermediate.subjectX500Principal.name} rootSignature=verified " +
            "leafIssuerMatches=${leaf.issuerX500Principal == intermediate.subjectX500Principal} chain=$outcome")
    }

    fun serverContext(): SSLContext {
        val manager = object : X509KeyManager {
            override fun getPrivateKey(alias: String) = key(tls)
            override fun getCertificateChain(alias: String) = arrayOf(cert(tls))
            override fun chooseServerAlias(type: String, issuers: Array<out Principal>?, socket: Socket?) =
                tls.takeIf { type == "EC" }
            override fun getServerAliases(type: String, issuers: Array<out Principal>?) = arrayOf(tls).takeIf { type == "EC" }
            override fun getClientAliases(type: String?, issuers: Array<out Principal>?) = null
            override fun chooseClientAlias(types: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = null
        }
        return SSLContext.getInstance("TLS").apply { init(arrayOf(manager), null, null) }
    }

    fun respond(payload: ByteArray) = answer(payload, cert(tls).encoded, cert(device).encoded)
    fun sign(bytes: ByteArray, sha256: Boolean): ByteArray =
        Signature.getInstance(if (sha256) "SHA256withRSA" else "SHA1withRSA").run {
            initSign(key(device))
            update(bytes)
            sign().also { event("AUTH channel binding signed algorithm=$algorithm") }
        }
    private external fun answer(payload: ByteArray, tlsCert: ByteArray, deviceCert: ByteArray): ByteArray?
}
