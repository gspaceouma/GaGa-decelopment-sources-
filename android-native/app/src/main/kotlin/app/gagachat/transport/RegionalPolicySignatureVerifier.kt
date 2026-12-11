package app.gagachat.transport

import java.security.PublicKey
import java.security.Signature
import java.util.Base64

/** Verifies the server's canonical policy payload against a pinned ECDSA public key. */
object RegionalPolicySignatureVerifier {
    fun verify(
        canonicalPayload: ByteArray,
        signatureBase64: String,
        trustedPublicKey: PublicKey,
    ): Boolean = runCatching {
        val verifier = Signature.getInstance("SHA256withECDSA")
        verifier.initVerify(trustedPublicKey)
        verifier.update(canonicalPayload)
        verifier.verify(Base64.getDecoder().decode(signatureBase64))
    }.getOrDefault(false)
}
