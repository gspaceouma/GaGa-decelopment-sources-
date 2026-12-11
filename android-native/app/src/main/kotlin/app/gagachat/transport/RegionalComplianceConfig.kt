package app.gagachat.transport

/** Server-issued, signature-verified policy snapshot. */
data class RegionalComplianceConfig(
    val policyVersion: Long,
    val userRegion: String?,
    val dataResidencyRegion: String?,
    val deploymentRegion: String?,
    val permittedTransferRegions: Set<String>,
    val crossBorderTransfersAllowed: Boolean,
    val messageRetentionDays: Int?,
    val mediaRetentionDays: Int?,
    val pushProvider: String?,
    val storageRegion: String?,
    val signingKeyId: String?,
    val policySignature: String?,
    val signatureVerified: Boolean,
    val status: String,
    val issuedAtEpochSeconds: Long,
    val expiresAtEpochSeconds: Long,
) {
    fun validate(nowEpochSeconds: Long): Validation {
        if (status != "ACTIVE") return Validation.Incomplete("No active regional policy is assigned to this account.")
        if (!signatureVerified || signingKeyId.isNullOrBlank() || policySignature.isNullOrBlank()) {
            return Validation.Invalid("Regional policy signature has not been verified.")
        }
        if (policyVersion <= 0) return Validation.Invalid("Policy version must be positive.")
        if (expiresAtEpochSeconds <= issuedAtEpochSeconds) return Validation.Invalid("Policy expiry must follow issue time.")
        if (nowEpochSeconds < issuedAtEpochSeconds) return Validation.Invalid("Policy is not valid yet.")
        if (nowEpochSeconds >= expiresAtEpochSeconds) return Validation.Expired
        if (messageRetentionDays != null && messageRetentionDays < 1) return Validation.Invalid("Message retention must be positive.")
        if (mediaRetentionDays != null && mediaRetentionDays < 1) return Validation.Invalid("Media retention must be positive.")
        if (userRegion.isNullOrBlank() || dataResidencyRegion.isNullOrBlank() ||
            deploymentRegion.isNullOrBlank() || storageRegion.isNullOrBlank()) {
            return Validation.Incomplete("The server has not configured data and storage residency.")
        }
        if (!crossBorderTransfersAllowed && userRegion != dataResidencyRegion) {
            return Validation.Invalid("Data residency conflicts with the no-cross-border policy.")
        }
        if (!crossBorderTransfersAllowed && permittedTransferRegions.any { it != dataResidencyRegion }) {
            return Validation.Invalid("Transfer allow-list conflicts with the no-cross-border policy.")
        }
        if (deploymentRegion != dataResidencyRegion &&
            (!crossBorderTransfersAllowed || deploymentRegion !in permittedTransferRegions)) {
            return Validation.Invalid("The active deployment region is not permitted by the residency policy.")
        }
        if (storageRegion != deploymentRegion &&
            (!crossBorderTransfersAllowed || storageRegion !in permittedTransferRegions)) {
            return Validation.Invalid("The storage region is not permitted by the residency policy.")
        }
        return Validation.Valid
    }

    sealed interface Validation {
        data object Valid : Validation
        data object Expired : Validation
        data class Invalid(val reason: String) : Validation
        data class Incomplete(val reason: String) : Validation
    }
}
