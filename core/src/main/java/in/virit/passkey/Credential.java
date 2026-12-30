package in.virit.passkey;

import java.time.Instant;
import java.util.UUID;

/**
 * One registered passkey as plain values, which is what lands on disk; the
 * platform's own types stay out of the files. {@code publicKey} is the X.509
 * encoding, written as Base64. Quarkus signs people in with that, Spring Security
 * with the {@code attestationObject} from the registration. Both platforms store
 * both, so the files move from one to the other. Passkeys stored before that
 * was kept have none, and work only on Quarkus.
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

    /** A fresh server-side identity for each enrollment, even if a credential id is reused. */
    public Credential(String credentialId, byte[] publicKey, long publicKeyAlgorithm, long counter,
                      UUID aaguid, String label, Instant createdAt, byte[] attestationObject) {
        this(credentialId, publicKey, publicKeyAlgorithm, counter, aaguid, label, createdAt, attestationObject,
                UUID.randomUUID().toString());
    }

    public Credential {
        if (registrationId == null) {
            registrationId = UUID.randomUUID().toString();
        }
    }

    public Credential withLabel(String name) {
        return new Credential(credentialId, publicKey, publicKeyAlgorithm, counter, aaguid, name, createdAt,
                attestationObject, registrationId);
    }

    public Credential withCounter(long newCounter) {
        return new Credential(credentialId, publicKey, publicKeyAlgorithm, newCounter, aaguid, label, createdAt,
                attestationObject, registrationId);
    }
}
