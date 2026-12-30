package in.virit.passkey;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * What the settings mean right now. With {@code passkey.enabled=false} nothing is
 * enforced and the application behaves exactly as it would without this library.
 * <p>
 * A public demo adds open registration on top: anyone may create an account with
 * a free username, always as an ordinary user, never as an administrator. The
 * number of accounts is capped and, with a retention set, old ones are removed.
 */
public class AuthConfig {

    private final PasskeySettings settings;
    private final UserStore users;
    private final SetupCode setupCode;

    /**
     * Resolves settings against the registered accounts.
     *
     * @param settings platform configuration
     * @param users    store used to detect first-administrator setup
     */
    public AuthConfig(PasskeySettings settings, UserStore users) {
        this.settings = settings;
        this.users = users;
        this.setupCode = new SetupCode(settings);
    }

    /** {@return whether passkey authentication is enabled} */
    public boolean authEnabled() {
        return settings.enabled();
    }

    /** {@return whether anyone may register as an ordinary user} */
    public boolean openRegistration() {
        return settings.enabled() && settings.openRegistration();
    }

    /** {@return the policy for views without an access annotation} */
    public ViewAccess.DefaultAccess defaultAccess() {
        return settings.defaultAccess();
    }

    /** {@return the administrator role followed by distinct application roles, excluding the implicit user role} */
    public List<String> assignableRoles() {
        return Stream.concat(Stream.of(User.ADMIN), settings.roles().stream().map(String::trim))
                .filter(role -> !role.isEmpty() && !role.equals(User.USER))
                .distinct().toList();
    }

    /** {@return the configured application name, falling back to the host of the public origin} */
    public String appName() {
        return settings.appName().orElseGet(() -> URI.create(settings.origin()).getHost());
    }

    /** The configured language of this library's texts, or null. */
    String language() {
        return settings.language().orElse(null);
    }

    /** {@return the account limit enforced during open registration} */
    public int maxUsers() {
        return settings.maxUsers();
    }

    /** {@return the retention period from first enrollment, or empty to keep accounts indefinitely} */
    public Optional<Duration> accountRetention() {
        return settings.accountRetention();
    }

    SetupCode setupCode() {
        return setupCode;
    }

    /**
     * Tells in the log how to register the first administrator, if there is none;
     * called by the platform once the application is up.
     */
    public void announceSetup() {
        if (bootstrapMode()) {
            setupCode.announce();
        }
    }

    /**
     * First-administrator setup requires sign-in to be enabled, open registration
     * to be disabled and no passkeys to be enrolled.
     *
     * @return whether the first administrator may enroll using the setup code
     */
    public boolean bootstrapMode() {
        return settings.enabled() && !settings.openRegistration() && !users.hasAnyCredential();
    }
}
