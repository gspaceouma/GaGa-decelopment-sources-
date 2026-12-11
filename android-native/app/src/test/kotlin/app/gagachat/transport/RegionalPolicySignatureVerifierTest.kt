package app.gagachat.transport

import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RegionalPolicySignatureVerifierTest {
    @Test fun acceptsTrustedSignatureAndRejectsTampering() {
        val generator = KeyPairGenerator.getInstance("EC").apply { initialize(256) }
        val pair = generator.generateKeyPair()
        val payload = "policy-version=1;region=BD".toByteArray()
        val signer = Signature.getInstance("SHA256withECDSA").apply {
            initSign(pair.private)
            update(payload)
        }
        val encoded = Base64.getEncoder().encodeToString(signer.sign())

        assertTrue(RegionalPolicySignatureVerifier.verify(payload, encoded, pair.public))
        assertFalse(RegionalPolicySignatureVerifier.verify("tampered".toByteArray(), encoded, pair.public))
    }
}
