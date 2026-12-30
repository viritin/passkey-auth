package in.virit.passkey;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Authorizes passkey enrollment. An invitation selects an existing account
 * on the server. Without an invitation, only the first administrator with
 * the setup code in {@link AuthConfig#bootstrapMode()} or a new user under
 * {@link AuthConfig#openRegistration()} may enroll.
 * <p>
 * Registration endpoints call {@link #begin} before issuing a challenge.
 * Once the framework has verified the response, they pass the credential
 * to {@link #complete}.
 */
public class Registration {

    /** Answers a GET with the creation options. */
    public static final String OPTIONS_PATH = "/passkey/register-options";
    /** Takes a POST of the created credential. */
    public static final String REGISTER_PATH = "/passkey/register";

    /** Kept out of request URLs and ordinary access logs. */
    public static final String INVITE_HEADER = "Passkey-Invite";

    /** The request header that carries the {@link SetupCode} to both. */
    public static final String SETUP_CODE_HEADER = "Passkey-Setup-Code";

    /** What a username may be: usable as a file name, and not too long. */
    public static final Pattern USERNAME = Pattern.compile("[a-zA-Z0-9._-]{1,32}");
    /** Spring Security calls every visitor who has not signed in by this name. */
    private static final String RESERVED = "anonymousUser";

    private final AuthConfig auth;
    private final UserStore users;

    /**
     * The display name given with a challenge request, by username: the request that
     * follows it carries the username alone. Kept briefly and bounded, as anyone can
     * ask for challenges.
     */
    private final Map<String, PendingName> pendingDisplayNames = new ConcurrentHashMap<>();

    private record PendingName(String displayName, Instant at) {
    }

    /**
     * Creates the registration service.
     *
     * @param auth  registration policy and initial setup code
     * @param users store for accounts and invitations
     */
    public Registration(AuthConfig auth, UserStore users) {
        this.auth = auth;
        this.users = users;
    }

    /**
     * Untrusted input from a registration request.
     *
     * @param token       invitation secret, or {@code null} for setup or open registration
     * @param username    requested login name, ignored for invitations
     * @param displayName optional name supplied when requesting a challenge
     * @param setupCode   code required for the first administrator
     */
    public record Request(String token, String username, String displayName, String setupCode) {
    }

    /**
     * The account a passkey may be registered for.
     *
     * @param username    login name to bind to the challenge
     * @param displayName name for the authenticator to display
     */
    public record Account(String username, String displayName) {
    }

    /**
     * Checks whether registration may start.
     *
     * @param request input for the challenge
     * @return the account to use in the creation options
     * @throws RefusedException if this visitor may not register
     */
    public Account begin(Request request) {
        User target = target(request);
        rememberDisplayName(target.username(), request.displayName());
        return new Account(target.username(), target.displayName());
    }

    /**
     * Rechecks eligibility, saves the verified passkey and consumes any invitation
     * in the same store operation.
     *
     * @param request    input for the registration response
     * @param credential passkey already verified by the framework
     * @return the account including its new passkey
     * @throws RefusedException if registration is no longer allowed or the passkey is already registered
     */
    public User complete(Request request, Credential credential) {
        User user = users.register(() -> target(request), credential, request.token());
        pendingDisplayNames.remove(user.username());
        return user;
    }

    private User target(Request request) {
        if (!auth.authEnabled()) {
            throw new RefusedException("Sign-in is not in use.");
        }
        if (request.token() != null) {
            InviteToken invite = users.findInvite(request.token()).filter(InviteToken::valid)
                    .orElseThrow(() -> new RefusedException("invitation.invalid.text"));
            // The account as it is now: its roles may have changed since the link was made
            return users.find(invite.username())
                    .orElseThrow(() -> new RefusedException("invitation.invalid.text"));
        }
        String username = request.username() == null ? "" : request.username().trim();
        if (auth.bootstrapMode()) {
            requireNoProblem(setupCodeProblem(request.setupCode()));
            requireNoProblem(nameProblem(username));
            if (users.taken(username)) {
                throw new RefusedException("username.taken");
            }
            return User.of(username, displayName(request, username), Set.of(User.ADMIN, User.USER));
        }
        if (auth.openRegistration()) {
            requireNoProblem(openRegistrationProblem(username));
            return User.of(username, displayName(request, username), Set.of(User.USER));
        }
        throw new RefusedException("Registration is only possible through an invitation link.");
    }

    private static void requireNoProblem(String problem) {
        if (problem != null) {
            throw new RefusedException(problem);
        }
    }

    /** Why this setup code does not do, or null if it does; the key of a text. The setup form asks first, here it is enforced. */
    String setupCodeProblem(String code) {
        return auth.setupCode().matches(code) ? null : "setup.wrong-code";
    }

    private static String nameProblem(String username) {
        if (username == null || !USERNAME.matcher(username).matches()) {
            return "username.invalid";
        }
        return username.equalsIgnoreCase(RESERVED) ? "username.reserved" : null;
    }

    /**
     * Why this username cannot be claimed under open registration right now, or
     * null if it can; the key of a text. The sign-up form asks the same before starting the ceremony,
     * so the user sees the reason; here it is enforced.
     */
    String openRegistrationProblem(String username) {
        String problem = nameProblem(username);
        if (problem != null) {
            return problem;
        }
        if (users.taken(username)) {
            return "username.taken";
        }
        if (users.count() >= auth.maxUsers()) {
            return "accounts.full";
        }
        return null;
    }

    /** The display name from this request, or the one given with the challenge, or the username; kept short. */
    private String displayName(Request request, String username) {
        String given = request.displayName();
        if (given == null) {
            PendingName pending = pendingDisplayNames.get(username);
            given = pending == null ? null : pending.displayName();
        }
        if (given == null || given.isBlank()) {
            return username;
        }
        given = given.trim();
        return given.length() > 64 ? given.substring(0, 64) : given;
    }

    private void rememberDisplayName(String username, String displayName) {
        Instant now = Instant.now();
        pendingDisplayNames.values().removeIf(p -> p.at().isBefore(now.minus(Duration.ofMinutes(10))));
        if (displayName != null && !displayName.isBlank() && pendingDisplayNames.size() < 1000) {
            pendingDisplayNames.put(username, new PendingName(displayName, now));
        }
    }
}
