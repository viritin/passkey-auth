package in.virit.passkey;

import java.time.Instant;
import java.util.Set;

/**
 * A single-use link for enrolling a passkey on a new or existing account.
 * The store keeps only a hash of the secret. Anyone with the link can enroll
 * a passkey while the invitation remains valid.
 *
 * @param token       secret carried in the registration link
 * @param username    account selected by the server
 * @param displayName account name at the time of lookup
 * @param roles       account roles at the time of lookup
 * @param expiry      instant at which the invitation stops working
 * @param used        whether the invitation has been consumed
 */
public record InviteToken(String token, String username, String displayName, Set<String> roles,
                          Instant expiry, boolean used) {

    /** Copies the account roles, treating missing roles as an empty set. */
    public InviteToken {
        roles = roles == null ? Set.of() : Set.copyOf(roles);
    }

    /**
     * Checks this snapshot. Look up the token again with {@link UserStore#findInvite}
     * to detect a replaced or consumed invitation.
     *
     * @return whether this copy is unused and has yet to expire
     */
    public boolean valid() {
        return !used && Instant.now().isBefore(expiry);
    }

    /** {@return a copy marked as used, without updating the store} */
    public InviteToken consumed() {
        return new InviteToken(token, username, displayName, roles, expiry, true);
    }
}
