package in.virit.passkey;

import java.time.Instant;
import java.util.UUID;

/**
 * A passkey in the shared storage format. Each platform stores the public key
 * used by Quarkus and the registration attestation used by Spring Security.
 * Older records without an attestation work only on Quarkus.
 *
 * @param credentialId       Base64url-encoded WebAuthn credential ID
 * @param publicKey          X.509-encoded public key
 * @param publicKeyAlgorithm COSE algorithm identifier
 * @param counter            last recorded signature counter
 * @param aaguid             identifier of the authenticator model
 * @param label              user-visible name of this passkey
 * @param createdAt          time of enrollment
 * @param attestationObject  WebAuthn attestation bytes, absent in older Quarkus records
 * @param registrationId     server-side ID binding sessions to this specific enrollment
 */
public record Credential(
        String credentialId,
        byte[] publicKey,
        long publicKeyAlgorithm,
        long counter,
        UUID aaguid,
        String label,
        Instant createdAt,
        byte[] attestationObject,
        String registrationId) {

    /**
     * Assigns a fresh registration ID even if the WebAuthn credential ID was used before.
     *
     * @param credentialId       Base64url-encoded WebAuthn credential ID
     * @param publicKey          X.509-encoded public key
     * @param publicKeyAlgorithm COSE algorithm identifier
     * @param counter            last recorded signature counter
     * @param aaguid             identifier of the authenticator model
     * @param label              user-visible name of this passkey
     * @param createdAt          time of enrollment
     * @param attestationObject  WebAuthn attestation bytes, absent in older Quarkus records
     */
    public Credential(String credentialId, byte[] publicKey, long publicKeyAlgorithm, long counter,
                      UUID aaguid, String label, Instant createdAt, byte[] attestationObject) {
        this(credentialId, publicKey, publicKeyAlgorithm, counter, aaguid, label, createdAt, attestationObject,
                UUID.randomUUID().toString());
    }

    /** Generates a registration ID when loading an older entry without one. */
    public Credential {
        if (registrationId == null) {
            registrationId = UUID.randomUUID().toString();
        }
    }

    /**
     * Renames this passkey without changing its registration ID.
     *
     * @param name new label
     * @return a copy with the new label
     */
    public Credential withLabel(String name) {
        return new Credential(credentialId, publicKey, publicKeyAlgorithm, counter, aaguid, name, createdAt,
                attestationObject, registrationId);
    }

    /**
     * Records the signature counter after authentication.
     *
     * @param newCounter counter reported by the authenticator
     * @return a copy with the new counter
     */
    public Credential withCounter(long newCounter) {
        return new Credential(credentialId, publicKey, publicKeyAlgorithm, newCounter, aaguid, label, createdAt,
                attestationObject, registrationId);
    }
}
