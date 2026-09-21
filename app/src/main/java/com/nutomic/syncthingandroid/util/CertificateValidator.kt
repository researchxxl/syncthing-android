package com.nutomic.syncthingandroid.util

import com.google.common.io.BaseEncoding
import java.io.ByteArrayInputStream
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.SignatureException
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateFactory
import java.security.cert.CertificateNotYetValidException
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.text.DateFormat
import javax.net.ssl.X509TrustManager

/**
 * Validates a user-supplied HTTPS certificate (+ private key) that is about to replace the local
 * Syncthing Web GUI certificate.
 *
 * The decisive check is [Check.TRUST]: it mirrors [com.nutomic.syncthingandroid.http.SyncthingTrustManager]
 * exactly (self-signed pin OR a chain that validates against the Android OS trust store via
 * [Util.getOsTrustManager]). If that passes, the app will be able to talk to Syncthing once the cert
 * is installed. The private-key match is best-effort: Syncthing's own `tls.LoadX509KeyPair` at the
 * post-replace restart is the authoritative arbiter, with automatic rollback on failure.
 */
object CertificateValidator {

    enum class Status { PASS, WARN, FAIL }

    /** The kinds of checks performed; the UI maps each to a localized title. */
    enum class Check { CHAIN, TRUST, VALIDITY, KEY }

    data class CheckResult(val check: Check, val status: Status, val detail: String? = null)

    data class CertInfo(
        val subject: String,
        val issuer: String,
        val notAfter: String,
        val selfSigned: Boolean,
    )

    class ValidationResult(
        /** Non-null when the files could not even be parsed into a cert + key pair. */
        val parseError: String?,
        val checks: List<CheckResult>,
        val canApply: Boolean,
        /** Normalized certificate PEM bytes to write (auto-corrected if the user swapped the pickers). */
        val certPem: ByteArray,
        /** Normalized private-key PEM bytes to write. */
        val keyPem: ByteArray,
        val info: CertInfo?,
    )

    private val NONCE = "syncthing-android-cert-key-match-probe".toByteArray()

    private const val KEY_UNCHECKABLE =
        "This Android version cannot check this key type against the certificate. Syncthing uses " +
                "its own crypto and may still accept it; if it does not, the change is rolled back."
    private const val KEY_DAMAGED = "The private key is damaged or incomplete."
    private const val KEY_UNNAMED_CURVE =
        "The private key does not name its curve. Syncthing only accepts named curves such as " +
                "prime256v1 — re-export the key without explicit curve parameters."

    /**
     * Validates the two picked files. The arguments are passed in the order the user assigned them
     * (certificate slot, key slot) but are auto-corrected if swapped, based on their PEM block type.
     *
     * @param osTrustManager the trust store to validate CA-signed chains against; defaults to the
     * Android OS trust store. Injectable so [Check.TRUST] can be exercised in unit tests, which have
     * no "AndroidCAStore".
     */
    fun validate(
        certSlot: ByteArray,
        keySlot: ByteArray,
        osTrustManager: X509TrustManager? = Util.getOsTrustManager(),
    ): ValidationResult {
        val aIsCert = looksLikeCertificate(certSlot)
        val bIsCert = looksLikeCertificate(keySlot)
        val aIsKey = looksLikeKey(certSlot)
        val bIsKey = looksLikeKey(keySlot)

        val certBytes: ByteArray
        val keyBytes: ByteArray
        when {
            aIsCert && bIsKey -> { certBytes = certSlot; keyBytes = keySlot }
            bIsCert && aIsKey -> { certBytes = keySlot; keyBytes = certSlot } // swapped
            aIsCert && bIsCert -> return fail("Both files are certificates — one must be the private key.", certSlot, keySlot)
            aIsKey && bIsKey -> return fail("Both files are private keys — one must be the certificate.", certSlot, keySlot)
            !aIsCert && !bIsCert -> return fail("No PEM certificate found in the selected files.", certSlot, keySlot)
            aIsCert -> { certBytes = certSlot; keyBytes = keySlot }
            else -> { certBytes = keySlot; keyBytes = certSlot }
        }

        val chain: List<X509Certificate> = try {
            parseChain(certBytes)
        } catch (e: Exception) {
            return fail("Could not read the certificate: ${e.message}", certSlot, keySlot)
        }
        if (chain.isEmpty()) {
            return fail("The certificate file contains no certificates.", certSlot, keySlot)
        }

        val leaf = chain.first()
        val checks = listOf(
            chainCheck(chain),
            trustCheck(chain, leaf, osTrustManager),
            validityCheck(chain),
            keyCheck(keyBytes, leaf),
        )

        val trust = checks.first { it.check == Check.TRUST }
        val validity = checks.first { it.check == Check.VALIDITY }
        val key = checks.first { it.check == Check.KEY }
        val canApply = trust.status == Status.PASS &&
                validity.status == Status.PASS &&
                key.status != Status.FAIL

        return ValidationResult(null, checks, canApply, certBytes, keyBytes, certInfo(leaf))
    }

    /** Parses the (currently installed) certificate file for display, or null if unreadable. */
    fun describe(certBytes: ByteArray): CertInfo? = try {
        parseChain(certBytes).firstOrNull()?.let { certInfo(it) }
    } catch (_: Exception) {
        null
    }

    /**
     * SHA-256 of the leaf certificate's DER encoding, or null if the PEM holds no readable
     * certificate.
     *
     * Used to tell whether the certificate on disk is still the one that was written: Syncthing
     * silently replaces an unloadable pair with a freshly generated self-signed certificate, so the
     * file having changed underneath us is the signal that the change did not take.
     */
    @JvmStatic
    fun leafFingerprint(certPem: ByteArray): String? = try {
        parseChain(certPem).firstOrNull()?.let { leaf ->
            MessageDigest.getInstance("SHA-256").digest(leaf.encoded)
                .joinToString("") { byte -> "%02x".format(byte) }
        }
    } catch (_: Exception) {
        null
    }

    // --- individual checks ---------------------------------------------------------------------

    private fun chainCheck(chain: List<X509Certificate>): CheckResult {
        if (chain.size == 1) {
            return if (isSelfSigned(chain[0]))
                CheckResult(Check.CHAIN, Status.PASS, "Self-signed certificate.")
            else
                CheckResult(
                    Check.CHAIN, Status.WARN,
                    "Only the leaf certificate is present — include the intermediate(s) so the chain is complete."
                )
        }
        for (i in 0 until chain.size - 1) {
            try {
                chain[i].verify(chain[i + 1].publicKey)
            } catch (_: Exception) {
                return CheckResult(
                    Check.CHAIN, Status.WARN,
                    "Certificates may be out of order or an intermediate is missing."
                )
            }
        }
        return CheckResult(Check.CHAIN, Status.PASS, "Full chain present (${chain.size} certificates).")
    }

    private fun trustCheck(
        chain: List<X509Certificate>,
        leaf: X509Certificate,
        osTrustManager: X509TrustManager?,
    ): CheckResult {
        // Self-signed pin path — mirrors SyncthingTrustManager.verifyAgainstPinnedCert.
        if (isSelfSigned(leaf)) {
            return CheckResult(Check.TRUST, Status.PASS, "Self-signed — the app will pin this certificate.")
        }
        val tm = osTrustManager
            ?: return CheckResult(Check.TRUST, Status.FAIL, "The Android trust store is unavailable.")
        return try {
            tm.checkServerTrusted(chain.toTypedArray(), TLS_AUTH_TYPE_UNKNOWN)
            CheckResult(
                Check.TRUST, Status.PASS,
                "Trusted by Android (chain validated; the hostname is intentionally not checked for the local connection)."
            )
        } catch (_: Exception) {
            CheckResult(
                Check.TRUST, Status.FAIL,
                "Not trusted by Android — install your root CA on the device and include the full chain."
            )
        }
    }

    private fun validityCheck(chain: List<X509Certificate>): CheckResult {
        for (c in chain) {
            try {
                c.checkValidity()
            } catch (_: CertificateExpiredException) {
                return CheckResult(Check.VALIDITY, Status.FAIL, "A certificate in the chain has expired.")
            } catch (_: CertificateNotYetValidException) {
                return CheckResult(Check.VALIDITY, Status.FAIL, "A certificate in the chain is not yet valid.")
            }
        }
        return CheckResult(
            Check.VALIDITY, Status.PASS,
            "Valid until ${DateFormat.getDateInstance().format(chain.first().notAfter)}."
        )
    }

    /**
     * Mirrors what Syncthing's `tls.LoadX509KeyPair` will do with the key, because the consequence of
     * getting it wrong is severe and silent: when the key pair fails to load, Syncthing does not
     * refuse to start — it generates a fresh self-signed certificate, overwriting the file we just
     * wrote (`lib/api/api.go` `getListener`). So anything Syncthing definitely cannot read has to be
     * a [Status.FAIL] here rather than an optimistic [Status.WARN].
     *
     * [Status.WARN] is reserved for "Syncthing can read this, but we cannot check it here": a key of
     * an algorithm this device's providers do not implement. That stays applyable, and the
     * post-restart fingerprint check in [com.nutomic.syncthingandroid.service.SyncthingService] is
     * the backstop. A legacy PKCS#1/SEC1 block is *not* one of those cases — it is rewrapped as
     * PKCS#8 below and checked exactly like one.
     */
    private fun keyCheck(keyBytes: ByteArray, leaf: X509Certificate): CheckResult {
        val text = String(keyBytes, Charsets.US_ASCII)

        // Two encrypted shapes: PKCS#8 ("ENCRYPTED PRIVATE KEY") and OpenSSL's traditional PEM, whose
        // block type is the ordinary "RSA PRIVATE KEY" and is only distinguishable by its DEK-Info
        // header. That check must therefore come before the legacy-format branch below.
        if (text.contains("BEGIN ENCRYPTED PRIVATE KEY") || text.contains("DEK-Info:")) {
            return CheckResult(
                Check.KEY, Status.FAIL,
                "The private key is encrypted. Syncthing cannot read encrypted keys — decrypt it first.",
            )
        }
        // Legacy formats. Recognising the marker is not enough: a truncated or corrupt block reaches
        // Syncthing as an unreadable key, which is the silent-regeneration case this class exists to
        // prevent. Rewrap as PKCS#8 so it goes through exactly the same decode-and-match path.
        if (text.contains("BEGIN RSA PRIVATE KEY")) {
            return legacyKeyCheck(keyBytes, "RSA PRIVATE KEY", leaf) { der ->
                toPkcs8(RSA_ENCRYPTION_ALGORITHM_ID, der)
            }
        }
        if (text.contains("BEGIN EC PRIVATE KEY")) {
            return legacyKeyCheck(keyBytes, "EC PRIVATE KEY", leaf) { der ->
                val curveOid = sec1CurveOid(der) ?: return@legacyKeyCheck null
                toPkcs8(derElement(TAG_SEQUENCE, EC_PUBLIC_KEY_OID + curveOid), der)
            }
        }
        if (!text.contains("BEGIN PRIVATE KEY")) {
            return CheckResult(Check.KEY, Status.FAIL, "No private key found in the selected file.")
        }

        val der = try {
            pemToDer(keyBytes, "PRIVATE KEY")
        } catch (_: Exception) {
            // The PEM envelope itself is broken, so Syncthing cannot read it either.
            return CheckResult(Check.KEY, Status.FAIL, "The private key could not be decoded.")
        }
        // Without this, a "PRIVATE KEY" block holding valid Base64 of arbitrary bytes makes every
        // KeyFactory throw and would be reported as a missing provider, i.e. WARN and applyable.
        if (!isWellFormedDerSequence(der)) {
            return CheckResult(Check.KEY, Status.FAIL, KEY_DAMAGED)
        }
        val privateKey = loadPkcs8(der)
            // Well-formed PKCS#8 that no installed provider understands — possibly a valid key of an
            // algorithm Syncthing supports and this device does not. Not ours to reject.
            ?: return CheckResult(Check.KEY, Status.WARN, KEY_UNCHECKABLE)

        return matchResult(privateKey, leaf)
    }

    /**
     * Checks a legacy PKCS#1 / SEC1 key by rewrapping its DER body in a PKCS#8 `PrivateKeyInfo`,
     * which is a pure re-encoding — the key material is carried verbatim in the `privateKey`
     * `OCTET STRING`. That buys the same decode-and-match quality as a native PKCS#8 key, so these
     * no longer have to be waved through as WARN.
     *
     * @param toPkcs8 wraps the decoded DER, or returns null when the structure carries too little
     * information to rewrap — a SEC1 block with no named-curve OID, which Syncthing cannot read
     * either, so null is a [Status.FAIL] rather than a [Status.WARN].
     */
    private fun legacyKeyCheck(
        keyBytes: ByteArray,
        kind: String,
        leaf: X509Certificate,
        toPkcs8: (ByteArray) -> ByteArray?,
    ): CheckResult {
        val der = try {
            pemToDer(keyBytes, kind)
        } catch (_: Exception) {
            return CheckResult(Check.KEY, Status.FAIL, "The private key could not be decoded.")
        }
        if (!isWellFormedDerSequence(der)) {
            return CheckResult(Check.KEY, Status.FAIL, KEY_DAMAGED)
        }
        // Only the EC wrapper can fail here, and only when the key carries explicit curve parameters
        // instead of a named-curve OID. Go rejects exactly that ("x509: invalid ECDSA parameters"),
        // so it is a certainty rather than something we merely could not check.
        val pkcs8 = toPkcs8(der)
            ?: return CheckResult(Check.KEY, Status.FAIL, KEY_UNNAMED_CURVE)
        val privateKey = loadPkcs8(pkcs8)
            ?: return CheckResult(Check.KEY, Status.WARN, KEY_UNCHECKABLE)

        return matchResult(privateKey, leaf)
    }

    private fun matchResult(privateKey: PrivateKey, leaf: X509Certificate): CheckResult =
        when (keyMatchesCert(privateKey, leaf)) {
            KeyMatch.MATCH ->
                CheckResult(Check.KEY, Status.PASS, "The private key matches the certificate.")
            KeyMatch.MISMATCH ->
                CheckResult(Check.KEY, Status.FAIL, "The private key does NOT match the certificate.")
            KeyMatch.UNKNOWN -> CheckResult(Check.KEY, Status.WARN, KEY_UNCHECKABLE)
        }

    // --- helpers -------------------------------------------------------------------------------

    private fun parseChain(bytes: ByteArray): List<X509Certificate> {
        val cf = CertificateFactory.getInstance("X.509")
        return cf.generateCertificates(ByteArrayInputStream(bytes)).map { it as X509Certificate }
    }

    private fun certInfo(leaf: X509Certificate) = CertInfo(
        subject = shortName(leaf.subjectX500Principal.name),
        issuer = shortName(leaf.issuerX500Principal.name),
        notAfter = DateFormat.getDateInstance().format(leaf.notAfter),
        selfSigned = isSelfSigned(leaf),
    )

    private fun isSelfSigned(c: X509Certificate): Boolean = try {
        c.verify(c.publicKey)
        c.subjectX500Principal == c.issuerX500Principal
    } catch (_: Exception) {
        false
    }

    /**
     * `authType` names the TLS key exchange, which only exists during a handshake — here we are
     * pre-validating a certificate, so there is nothing to name. `"UNKNOWN"` asks the trust manager
     * for chain validation without tying it to a key-exchange method.
     *
     * Deriving it from the key algorithm instead (`"EC"`, `"RSA"`) happens to work on Android, whose
     * trust manager only requires the value to be non-empty, but it is not a valid TLS auth type:
     * a strict implementation rejects `"EC"` outright ("Unknown authType") and reads `"RSA"` as
     * static RSA key exchange, which then demands a `keyEncipherment` key usage a normal TLS server
     * certificate does not have. Either way the result is a spurious [Status.FAIL] here while the
     * real connection succeeds.
     */
    private const val TLS_AUTH_TYPE_UNKNOWN = "UNKNOWN"

    /**
     * Loads a PKCS#8 key by trying each algorithm this app cares about, the way Go's `parsePrivateKey`
     * tries each format. Deriving the algorithm from the *certificate* instead would misreport a
     * genuine key/certificate algorithm mismatch as an unreadable key.
     *
     * @return null when no installed provider accepts the (well-formed) key.
     */
    private fun loadPkcs8(der: ByteArray): PrivateKey? {
        val spec = PKCS8EncodedKeySpec(der)
        for (algorithm in listOf("RSA", "EC", "Ed25519")) {
            try {
                return KeyFactory.getInstance(algorithm).generatePrivate(spec)
            } catch (_: Exception) {
                // Wrong algorithm for this key, or unsupported on this device — try the next.
            }
        }
        return null
    }

    private enum class KeyMatch { MATCH, MISMATCH, UNKNOWN }

    /**
     * Signs a probe with the private key and verifies it with the certificate's public key.
     *
     * [KeyMatch.UNKNOWN] and [KeyMatch.MISMATCH] must stay distinct: conflating them meant a valid
     * Ed25519 pair — which Syncthing accepts — was reported as a mismatch and could not be applied,
     * because the signature algorithm was simply unknown to this function. Anything we cannot verify
     * is UNKNOWN, never a mismatch.
     */
    private fun keyMatchesCert(privateKey: PrivateKey, leaf: X509Certificate): KeyMatch {
        // A key and certificate of different algorithms can never belong together, and saying so here
        // avoids reporting the resulting InvalidKeyException as "unverifiable".
        if (canonicalAlgorithm(privateKey.algorithm) != canonicalAlgorithm(leaf.publicKey.algorithm)) {
            return KeyMatch.MISMATCH
        }
        val sigAlg = when (canonicalAlgorithm(privateKey.algorithm)) {
            "RSA" -> "SHA256withRSA"
            "EC" -> "SHA256withECDSA"
            // Signature support for Ed25519 only exists on newer Android versions; where it is
            // missing this falls through to UNKNOWN rather than a false mismatch.
            "ED25519" -> "Ed25519"
            else -> return KeyMatch.UNKNOWN
        }
        return try {
            val signer = Signature.getInstance(sigAlg)
            signer.initSign(privateKey)
            signer.update(NONCE)
            val sig = signer.sign()
            val verifier = Signature.getInstance(sigAlg)
            verifier.initVerify(leaf.publicKey)
            verifier.update(NONCE)
            if (verifier.verify(sig)) KeyMatch.MATCH else KeyMatch.MISMATCH
        } catch (_: SignatureException) {
            // Some providers reject a signature made by the wrong key by throwing rather than
            // returning false.
            KeyMatch.MISMATCH
        } catch (_: Exception) {
            KeyMatch.UNKNOWN
        }
    }

    private fun canonicalAlgorithm(algorithm: String): String =
        when (val upper = algorithm.uppercase()) {
            "ECDSA" -> "EC"
            "EDDSA" -> "ED25519"
            else -> upper
        }

    // --- DER -----------------------------------------------------------------------------------
    //
    // Just enough DER to tell a damaged private key from an intact one and to rewrap a legacy block
    // as PKCS#8. A full ASN.1 library is not worth pulling into the APK for two structures, and
    // BouncyCastle is not a runtime dependency of this project.

    private const val TAG_INTEGER = 0x02
    private const val TAG_OCTET_STRING = 0x04
    private const val TAG_OID = 0x06
    private const val TAG_SEQUENCE = 0x30
    /** Context tag [0], the `parameters` field of a SEC1 `ECPrivateKey`. */
    private const val TAG_CONTEXT_0 = 0xA0

    /** `AlgorithmIdentifier` for rsaEncryption (1.2.840.113549.1.1.1), whose parameters are NULL. */
    private val RSA_ENCRYPTION_ALGORITHM_ID = byteArrayOf(
        0x30, 0x0D, 0x06, 0x09, 0x2A, 0x86.toByte(), 0x48, 0x86.toByte(),
        0xF7.toByte(), 0x0D, 0x01, 0x01, 0x01, 0x05, 0x00,
    )

    /** `id-ecPublicKey` (1.2.840.10045.2.1); the named-curve OID follows it as the parameters. */
    private val EC_PUBLIC_KEY_OID = byteArrayOf(
        0x06, 0x07, 0x2A, 0x86.toByte(), 0x48, 0xCE.toByte(), 0x3D, 0x02, 0x01,
    )

    /** A tag-length-value header: where its contents start and how far they run. */
    private class Tlv(val tag: Int, val contentStart: Int, val length: Int) {
        val end get() = contentStart + length
    }

    /**
     * Reads the TLV header at [offset], or null if it is not well-formed DER or its contents run
     * past [limit]. Rejects what DER itself forbids and these structures never use: high tag
     * numbers, indefinite lengths, and lengths too large to be a private key.
     */
    private fun readTlv(b: ByteArray, offset: Int, limit: Int): Tlv? {
        if (offset + 2 > limit) return null
        val tag = b[offset].toInt() and 0xFF
        if (tag and 0x1F == 0x1F) return null
        var i = offset + 1
        val first = b[i].toInt() and 0xFF
        i++
        val length: Int
        if (first and 0x80 == 0) {
            length = first
        } else {
            val byteCount = first and 0x7F
            if (byteCount == 0 || byteCount > 3 || i + byteCount > limit) return null
            var value = 0
            for (k in 0 until byteCount) {
                value = (value shl 8) or (b[i + k].toInt() and 0xFF)
            }
            length = value
            i += byteCount
        }
        if (i + length > limit) return null
        return Tlv(tag, i, length)
    }

    /**
     * Whether [der] is a single SEQUENCE whose declared length ends exactly at the end of the
     * payload. Both PKCS#8 `PrivateKeyInfo` and the legacy `RSAPrivateKey` / `ECPrivateKey` are
     * shaped that way, so a truncated, padded or otherwise damaged block fails here — which is the
     * point, since Syncthing responds to an unreadable key by silently generating its own.
     */
    private fun isWellFormedDerSequence(der: ByteArray): Boolean {
        val tlv = readTlv(der, 0, der.size) ?: return false
        return tlv.tag == TAG_SEQUENCE && tlv.end == der.size
    }

    /**
     * The named-curve OID of a SEC1 `ECPrivateKey`, as a complete DER element ready to be used as
     * the `parameters` of a PKCS#8 `AlgorithmIdentifier`. Null when the optional `[0] parameters`
     * field is absent, which leaves the curve implicit and the key unrewrappable.
     */
    private fun sec1CurveOid(der: ByteArray): ByteArray? {
        val seq = readTlv(der, 0, der.size) ?: return null
        var p = seq.contentStart
        while (p < seq.end) {
            val field = readTlv(der, p, seq.end) ?: return null
            if (field.tag == TAG_CONTEXT_0) {
                val oid = readTlv(der, field.contentStart, field.end) ?: return null
                return if (oid.tag == TAG_OID) der.copyOfRange(field.contentStart, oid.end) else null
            }
            p = field.end
        }
        return null
    }

    private fun derLength(n: Int): ByteArray = when {
        n < 0x80 -> byteArrayOf(n.toByte())
        n < 0x100 -> byteArrayOf(0x81.toByte(), n.toByte())
        n < 0x10000 -> byteArrayOf(0x82.toByte(), (n shr 8).toByte(), n.toByte())
        else -> byteArrayOf(0x83.toByte(), (n shr 16).toByte(), (n shr 8).toByte(), n.toByte())
    }

    private fun derElement(tag: Int, content: ByteArray): ByteArray =
        byteArrayOf(tag.toByte()) + derLength(content.size) + content

    /**
     * `PrivateKeyInfo ::= SEQUENCE { version INTEGER (0), privateKeyAlgorithm AlgorithmIdentifier,
     * privateKey OCTET STRING }` — the legacy DER goes into the OCTET STRING unchanged.
     */
    private fun toPkcs8(algorithmId: ByteArray, privateKeyDer: ByteArray): ByteArray =
        derElement(
            TAG_SEQUENCE,
            derElement(TAG_INTEGER, byteArrayOf(0)) +
                    algorithmId +
                    derElement(TAG_OCTET_STRING, privateKeyDer),
        )

    /**
     * Uses Guava rather than `android.util.Base64` deliberately: it keeps this class free of Android
     * APIs so it can be unit-tested on the JVM without Robolectric. `java.util.Base64` is not an
     * option — it needs API 26 and `min-sdk` is 23.
     */
    private fun pemToDer(pem: ByteArray, kind: String): ByteArray {
        val text = String(pem, Charsets.US_ASCII)
        val begin = "-----BEGIN $kind-----"
        val end = "-----END $kind-----"
        val b = text.indexOf(begin)
        val e = text.indexOf(end)
        require(b in 0..<e) { "PEM block not found" }
        val body = text.substring(b + begin.length, e).replace("\\s".toRegex(), "")
        return BaseEncoding.base64().decode(body)
    }

    private fun looksLikeCertificate(bytes: ByteArray): Boolean =
        String(bytes, Charsets.US_ASCII).contains("-----BEGIN CERTIFICATE-----")

    private fun looksLikeKey(bytes: ByteArray): Boolean =
        String(bytes, Charsets.US_ASCII).contains("PRIVATE KEY-----")

    private fun shortName(dn: String): String =
        dn.split(",").map { it.trim() }.firstOrNull { it.startsWith("CN=", true) }?.substring(3) ?: dn

    private fun fail(message: String, certSlot: ByteArray, keySlot: ByteArray) =
        ValidationResult(message, emptyList(), false, certSlot, keySlot, null)
}
