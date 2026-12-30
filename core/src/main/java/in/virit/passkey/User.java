package in.virit.passkey;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * An application user, stored as one JSON file. Passwordless: identity is proven
 * by the registered {@link Credential}s (passkeys). The platform's own security
 * gets the {@code roles} too.
 */
public record User(String username, String displayName, Set<String> roles, List<Credential> credentials,
                   String accountId, Instant firstRegisteredAt) {

    public User(String username, String displayName, Set<String> roles, List<Credential> credentials) {
        this(username, displayName, roles, credentials, UUID.randomUUID().toString(), null);
    }

    /** May manage users. */
    public static final String ADMIN = "admin";
    /** Everyone with an account. */
    public static final String USER = "user";

    public User {
        roles = roles == null ? Set.of() : Set.copyOf(roles);
        credentials = credentials == null ? List.of() : List.copyOf(credentials);
        if (firstRegisteredAt == null) {
            firstRegisteredAt = credentials.stream().map(Credential::createdAt).min(Instant::compareTo).orElse(null);
        }
    }

    public static User of(String username, String displayName, Set<String> roles) {
        return new User(username, displayName, new LinkedHashSet<>(roles), List.of());
    }

    public boolean isAdmin() {
        return roles.contains(ADMIN);
    }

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

    public User withProfile(String displayName, Set<String> roles) {
        return new User(username, displayName, roles, credentials, accountId, firstRegisteredAt);
    }
}
