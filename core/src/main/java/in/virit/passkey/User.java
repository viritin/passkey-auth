package in.virit.passkey;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * An account and its enrolled passkeys. The store keeps one JSON file per account.
 *
 * @param username          the account's login name
 * @param displayName       the name shown to the user
 * @param roles             the complete set of application roles
 * @param credentials       the passkeys enrolled for this account
 * @param accountId         unique identity of this account, even if a deleted username is reused
 * @param firstRegisteredAt time of first enrollment, or {@code null} to derive it from the passkeys
 */
public record User(String username, String displayName, Set<String> roles, List<Credential> credentials,
                   String accountId, Instant firstRegisteredAt) {

    /**
     * Creates an account with a new account ID.
     *
     * @param username    the account's login name
     * @param displayName the name shown to the user
     * @param roles       the complete set of application roles
     * @param credentials the passkeys enrolled for this account
     */
    public User(String username, String displayName, Set<String> roles, List<Credential> credentials) {
        this(username, displayName, roles, credentials, UUID.randomUUID().toString(), null);
    }

    /** May manage users. */
    public static final String ADMIN = "admin";
    /** Everyone with an account. */
    public static final String USER = "user";

    /** Copies the collections and derives any missing enrollment time from the oldest passkey. */
    public User {
        roles = roles == null ? Set.of() : Set.copyOf(roles);
        credentials = credentials == null ? List.of() : List.copyOf(credentials);
        if (firstRegisteredAt == null) {
            firstRegisteredAt = credentials.stream().map(Credential::createdAt).min(Instant::compareTo).orElse(null);
        }
    }

    /**
     * Creates an account awaiting its first passkey.
     *
     * @param username    the account's login name
     * @param displayName the name shown to the user
     * @param roles       the complete set of application roles
     * @return a new account with no credentials
     */
    public static User of(String username, String displayName, Set<String> roles) {
        return new User(username, displayName, new LinkedHashSet<>(roles), List.of());
    }

    /** {@return whether the account has the {@link #ADMIN} role} */
    public boolean isAdmin() {
        return roles.contains(ADMIN);
    }

    /**
     * Adds a passkey to a copy of this account.
     *
     * @param credential the new enrollment
     * @return the updated account
     */
    public User withAdded(Credential credential) {
        var next = new ArrayList<>(credentials);
        next.add(credential);
        return withCredentials(next);
    }

    User withoutPasskey(String registrationId) {
        var kept = credentials.stream().filter(c -> !c.registrationId().equals(registrationId)).toList();
        if (kept.isEmpty()) {
            throw new RefusedException("account.last");
        }
        return withCredentials(kept);
    }

    User withCredentials(List<Credential> updated) {
        return new User(username, displayName, roles, updated, accountId, firstRegisteredAt);
    }

    /**
     * Replaces the profile while keeping the account ID and passkeys.
     *
     * @param displayName the name shown to the user
     * @param roles       the complete set of application roles
     * @return the updated account
     */
    public User withProfile(String displayName, Set<String> roles) {
        return new User(username, displayName, roles, credentials, accountId, firstRegisteredAt);
    }
}
