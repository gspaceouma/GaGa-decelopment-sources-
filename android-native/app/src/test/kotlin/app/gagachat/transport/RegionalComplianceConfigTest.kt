package app.gagachat.transport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RegionalComplianceConfigTest {
    private fun config(
        allowCrossBorder: Boolean = true,
        permitted: Set<String> = setOf("BD", "SG"),
        expires: Long = 2_000,
        dataRegion: String? = "SG",
        storageRegion: String? = "SG",
    ) = RegionalComplianceConfig(
        policyVersion = 1,
        userRegion = "BD",
        dataResidencyRegion = dataRegion,
        deploymentRegion = "SG",
        permittedTransferRegions = permitted,
        crossBorderTransfersAllowed = allowCrossBorder,
        messageRetentionDays = 365,
        mediaRetentionDays = 90,
        pushProvider = "fcm",
        storageRegion = storageRegion,
        signingKeyId = "gaga-regional-v1",
        policySignature = "signed-payload",
        signatureVerified = true,
        status = "ACTIVE",
        issuedAtEpochSeconds = 1_000,
        expiresAtEpochSeconds = expires,
    )

    @Test fun validPolicyPasses() {
        assertEquals(RegionalComplianceConfig.Validation.Valid, config().validate(1_500))
    }

    @Test fun expiredPolicyIsRejected() {
        assertEquals(RegionalComplianceConfig.Validation.Expired, config(expires = 1_400).validate(1_500))
    }

    @Test fun missingResidencyIsNotTreatedAsCompliant() {
        assertTrue(config(dataRegion = null).validate(1_500) is RegionalComplianceConfig.Validation.Incomplete)
    }

    @Test fun noCrossBorderPolicyRejectsForeignAllowList() {
        assertTrue(
            config(allowCrossBorder = false, permitted = setOf("SG", "BD"))
                .validate(1_500) is RegionalComplianceConfig.Validation.Invalid,
        )
    }
}
