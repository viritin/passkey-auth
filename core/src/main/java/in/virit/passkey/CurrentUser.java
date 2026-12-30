package in.virit.passkey;

import com.vaadin.flow.server.VaadinSession;

import java.io.Serializable;
import java.util.Optional;
import java.util.Set;

/**
 * The signed-in user for the current browser session, cached in the
 * {@link VaadinSession}. {@link ViewAccess} learns who it is on a real HTTP
 * request; keeping it in the session means the navigation gate works the
 * same over the websocket that {@code @Push} uses, where Quarkus's request-scoped
 * identity is not available.
 */
public final class CurrentUser {

    private CurrentUser() {
    }

    /**
     * Session snapshot refreshed on navigation. For authorization against current
     * roles use {@link ViewAccess#hasRole(String)}.
     *
     * @param username       login name
     * @param roles          roles at the last refresh
     * @param registrationId server-side ID of the enrollment used to sign in
     */
    public record AuthUser(String username, Set<String> roles, String registrationId) implements Serializable {
        /** {@return whether the cached roles include {@link User#ADMIN}} */
        public boolean isAdmin() {
            return hasRole(User.ADMIN);
        }

        /**
         * Checks the roles cached in the session.
         *
         * @param role role to look for
         * @return whether the role was present at the last refresh
         */
        public boolean hasRole(String role) {
            return roles.contains(role);
        }
    }

    /**
     * Stores the authenticated identity in the current Vaadin session.
     *
     * @param user snapshot of the authenticated account
     */
    public static void set(AuthUser user) {
        VaadinSession.getCurrent().setAttribute(AuthUser.class, user);
    }

    /** {@return the cached identity, or empty if there is no session or signed-in user} */
    public static Optional<AuthUser> get() {
        VaadinSession session = VaadinSession.getCurrent();
        return session == null ? Optional.empty() : Optional.ofNullable(session.getAttribute(AuthUser.class));
    }

    /** Clears the cached identity. The platform handles sign-out separately. */
    public static void clear() {
        VaadinSession session = VaadinSession.getCurrent();
        if (session != null) {
            session.setAttribute(AuthUser.class, null);
        }
    }
}
