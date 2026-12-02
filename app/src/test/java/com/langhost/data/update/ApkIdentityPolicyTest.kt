package com.langhost.data.update

import org.junit.Assert.*
import org.junit.Test

class ApkIdentityPolicyTest {
    private val signer = "a".repeat(64)
    private val other = "b".repeat(64)
    private val metadata = ReleaseMetadata(1, "com.langhost", "1.0.1", 6,
        "LanGhost-1.0.1.apk", 1234, "c".repeat(64))
    private val installed = ApkIdentity("com.langhost", "1.0.0", 5, setOf(signer))
    private val candidate = installed.copy(versionName = "1.0.1", versionCode = 6)

    @Test fun acceptsMatchingPackageNewVersionAndCurrentSigner() {
        assertNull(ApkIdentityPolicy.reject(metadata, installed, candidate))
    }

    @Test fun rejectsWrongPackageAndMisleadingMetadata() {
        assertEquals(ApkRejection.PACKAGE, ApkIdentityPolicy.reject(metadata, installed,
            candidate.copy(packageName = "other.app")))
        assertEquals(ApkRejection.PACKAGE, ApkIdentityPolicy.reject(metadata.copy(packageName = "other.app"),
            installed, candidate))
    }

    @Test fun rejectsEqualOlderOrMismatchedEmbeddedVersions() {
        for (code in listOf(4L, 5L, 7L)) {
            assertEquals(ApkRejection.VERSION, ApkIdentityPolicy.reject(metadata, installed,
                candidate.copy(versionCode = code)))
        }
        assertEquals(ApkRejection.VERSION, ApkIdentityPolicy.reject(metadata, installed,
            candidate.copy(versionName = "1.0.2")))
        assertEquals(ApkRejection.VERSION, ApkIdentityPolicy.reject(metadata, installed.copy(versionCode = 6), candidate))
    }

    @Test fun rejectsMissingUnknownOrAdditionalSigners() {
        for (signers in listOf(emptySet(), setOf(other), setOf(signer, other))) {
            assertEquals(ApkRejection.SIGNER, ApkIdentityPolicy.reject(metadata, installed,
                candidate.copy(signerSha256 = signers)))
        }
        assertEquals(ApkRejection.SIGNER, ApkIdentityPolicy.reject(metadata,
            installed.copy(signerSha256 = emptySet()), candidate))
    }

    @Test fun comparesExactSignerSetsWithoutOrderingOrRotationAssumptions() {
        assertNull(ApkIdentityPolicy.reject(metadata, installed.copy(signerSha256 = linkedSetOf(signer, other)),
            candidate.copy(signerSha256 = linkedSetOf(other, signer))))
        assertEquals(ApkRejection.SIGNER, ApkIdentityPolicy.reject(metadata,
            installed.copy(signerSha256 = setOf(signer, other)), candidate))
    }
}
