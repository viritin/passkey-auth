package in.virit.passkey;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Stores one JSON file per account, including its latest invitation. Use a single
 * store in one server process per directory. Reads use in-memory indexes. Writes
 * are serialized and become visible after atomic file replacement.
 * <p>
 * Public mutations are for trusted server code. Callers must authorize the
 * operation and validate usernames before provisioning accounts. Use
 * {@link Registration} for browser registration requests.
 */
public class UserStore {

    private static final Logger LOG = LoggerFactory.getLogger(UserStore.class);
    private static final JsonMapper MAPPER = JsonMapper.builder()
            .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    private final Path root;
    private final Consumer<UserDeleted> onDeleted;

    // Secondary indexes only locate a candidate. Always check the current account.
    private final ConcurrentHashMap<String, Account> accounts = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> nameByRegistration = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> nameByCredential = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> nameByTokenHash = new ConcurrentHashMap<>();

    private record Account(User user, StoredInvite invite) {
        InviteToken link(String token) {
            return new InviteToken(token, user.username(), user.displayName(), user.roles(), invite.expiry(), invite.used());
        }
    }

    private record StoredInvite(String tokenHash, Instant expiry, boolean used) {
        StoredInvite consumed() {
            return new StoredInvite(tokenHash, expiry, true);
        }
    }

    /** Keep the original flat JSON shape without exposing invitations through User. */
    private record StoredUser(String username, String displayName, Set<String> roles, List<Credential> credentials,
                              String accountId, Instant firstRegisteredAt, StoredInvite invite) {
        StoredUser(User user, StoredInvite invite) {
            this(user.username(), user.displayName(), user.roles(), user.credentials(), user.accountId(),
                    user.firstRegisteredAt(), invite);
        }
    }

    /**
     * Loads accounts and upgrades older records that lack an account ID.
     *
     * @param root      directory containing the {@code users} subdirectory
     * @param onDeleted callback invoked after an account has been removed
     */
    public UserStore(Path root, Consumer<UserDeleted> onDeleted) {
        this.root = root;
        this.onDeleted = onDeleted;
        load();
        LOG.info("Loaded {} user(s) from {}", accounts.size(), root.toAbsolutePath());
    }

    private void load() {
        Path dir = root.resolve("users");
        if (Files.notExists(dir)) {
            return;
        }
        try (var files = Files.list(dir)) {
            for (Path file : files.filter(p -> p.getFileName().toString().endsWith(".json")).toList()) {
                StoredUser row = MAPPER.readValue(Files.readString(file), StoredUser.class);
                if (!file.equals(userFile(row.username()))) {
                    throw new IllegalStateException("Unexpected account file " + file);
                }
                if (row.accountId() == null) {
                    // Pre-beta accounts keep their passkeys. Old standalone links and
                    // username-only sessions cannot be bound to the new account id.
                    save(new User(row.username(), row.displayName(), row.roles(), row.credentials()), null);
                } else {
                    User user = new User(row.username(), row.displayName(), row.roles(), row.credentials(),
                            row.accountId(), row.firstRegisteredAt());
                    publish(user, row.invite());
                }
            }
        } catch (IOException e) {
            // An unreadable store must not reopen first-administrator setup.
            throw new IllegalStateException("Could not read " + dir, e);
        }
    }

    /**
     * Looks up an account by name.
     *
     * @param username exact login name
     * @return the account if present
     */
    public Optional<User> find(String username) {
        return Optional.ofNullable(accounts.get(username)).map(Account::user);
    }

    /**
     * A session is valid only while the exact passkey used to open it is still enrolled.
     *
     * @param id server-side {@link Credential#registrationId()} from the session
     * @return the current account if the passkey is still enrolled
     */
    public Optional<User> findByRegistrationId(String id) {
        return id == null ? Optional.empty() : Optional.ofNullable(nameByRegistration.get(id))
                .flatMap(this::find).filter(user -> user.credentials().stream()
                        .anyMatch(c -> id.equals(c.registrationId())));
    }

    Optional<User> findCurrent(CurrentUser.AuthUser signedIn) {
        return findByRegistrationId(signedIn.registrationId());
    }

    private User current(User expected) {
        return find(expected.username()).filter(user -> user.accountId().equals(expected.accountId()))
                .orElseThrow(() -> new RefusedException("users.gone", expected.username()));
    }

    /**
     * Names differing only in case would share a file on some file systems.
     *
     * @param username proposed login name
     * @return whether the name is taken, ignoring case
     */
    public boolean taken(String username) {
        return accounts.keySet().stream().anyMatch(username::equalsIgnoreCase);
    }

    /** {@return all accounts, including those awaiting their first passkey, in unspecified order} */
    public List<User> all() {
        return accounts.values().stream().map(Account::user).toList();
    }

    /**
     * Locates the passkey presented during sign-in.
     *
     * @param credentialId WebAuthn credential ID
     * @return the passkey and its owner if still enrolled
     */
    public Optional<Located> findByCredentialId(String credentialId) {
        return Optional.ofNullable(nameByCredential.get(credentialId)).flatMap(this::find)
                .flatMap(u -> u.credentials().stream()
                        .filter(c -> c.credentialId().equals(credentialId)).findFirst()
                        .map(c -> new Located(u.username(), c)));
    }

    /**
     * Looks up the current roles of an account.
     *
     * @param username exact login name
     * @return its roles, or an empty set for an unknown account
     */
    public Set<String> rolesFor(String username) {
        return find(username).map(User::roles).orElseGet(Set::of);
    }

    /** {@return whether any account has an enrolled passkey} */
    public boolean hasAnyCredential() {
        return accounts.values().stream().anyMatch(a -> !a.user().credentials().isEmpty());
    }

    /** {@return the number of accounts, including those awaiting their first passkey} */
    public int count() {
        return accounts.size();
    }

    /**
     * Creates an account or updates its profile, preserving any enrolled passkeys.
     *
     * @param username    the account's login name
     * @param displayName the name shown to the user
     * @param roles       the complete set of application roles
     * @throws RefusedException if a name differs only in case or the last active administrator would be demoted
     */
    public synchronized void ensureUser(String username, String displayName, Set<String> roles) {
        if (find(username).isPresent()) {
            updateProfile(username, displayName, roles);
        } else if (!createIfAbsent(username, displayName, roles)) {
            throw new RefusedException("username.taken");
        }
    }

    /**
     * Replaces the display name and roles of an existing account.
     *
     * @param username    the account's login name
     * @param displayName the name shown to the user
     * @param roles       the complete set of application roles
     * @throws RefusedException if the account is missing or the last active administrator would be demoted
     */
    public synchronized void updateProfile(String username, String displayName, Set<String> roles) {
        User user = find(username).orElseThrow(() -> new RefusedException("users.gone", username));
        if (!roles.contains(User.ADMIN) && isOnlyAdmin(user)) {
            throw new RefusedException("users.only-admin", username);
        }
        save(user.withProfile(displayName, roles), accounts.get(username).invite());
    }

    /**
     * An invited administrator without a passkey cannot take over.
     *
     * @param user account to check
     * @return whether this is the only administrator with an enrolled passkey
     */
    public boolean isOnlyAdmin(User user) {
        return canAdminister(user) && accounts.values().stream().map(Account::user)
                .noneMatch(other -> !other.username().equals(user.username()) && canAdminister(other));
    }

    private static boolean canAdminister(User user) {
        return user.isAdmin() && !user.credentials().isEmpty();
    }

    /**
     * Creates an account without passkeys if its name is free.
     *
     * @param username    the account's login name
     * @param displayName the name shown to the user
     * @param roles       the complete set of application roles
     * @return whether the account was created
     */
    public synchronized boolean createIfAbsent(String username, String displayName, Set<String> roles) {
        if (taken(username)) {
            return false;
        }
        save(User.of(username, displayName, roles), null);
        return true;
    }

    /**
     * Adds an enrollment directly. Use {@link Registration#complete} for invitations
     * so that the store also checks eligibility and consumes the link.
     *
     * @param username   exact login name
     * @param credential verified passkey with a unique credential ID
     * @throws RefusedException if the account is missing
     */
    public synchronized void addCredential(String username, Credential credential) {
        User user = find(username).orElseThrow(() -> new RefusedException("users.gone", username));
        save(user.withAdded(credential), accounts.get(username).invite());
    }

    /** Recheck eligibility under the same lock as deletion, role changes and invite creation. */
    synchronized User register(Supplier<User> eligibleAccount, Credential credential, String token) {
        User user = eligibleAccount.get();
        if (nameByCredential.containsKey(credential.credentialId())) {
            throw new RefusedException("invitation.failed");
        }
        StoredInvite spent = token == null ? null : accounts.get(user.username()).invite().consumed();
        User registered = user.withAdded(credential);
        save(registered, spent);
        return registered;
    }

    /**
     * Updates the counter if the passkey is still enrolled.
     *
     * @param credentialId WebAuthn credential ID
     * @param counter      new signature counter
     */
    public synchronized void updateCounter(String credentialId, long counter) {
        findByCredentialId(credentialId).ifPresent(located -> {
            Account account = accounts.get(located.username());
            User user = account.user();
            List<Credential> updated = user.credentials().stream()
                    .map(c -> c.credentialId().equals(credentialId) ? c.withCounter(counter) : c)
                    .toList();
            save(user.withCredentials(updated), account.invite());
        });
    }

    /**
     * Deletes the account, its passkeys and its invitation if present.
     *
     * @param username exact login name
     * @throws RefusedException if this is the last administrator with a passkey
     */
    public synchronized void delete(String username) {
        find(username).ifPresent(this::delete);
    }

    synchronized void delete(User expected) {
        User user = current(expected);
        if (isOnlyAdmin(user)) {
            throw new RefusedException("users.only-admin", user.username());
        }
        String name = user.username();
        try {
            Files.deleteIfExists(userFile(name));
        } catch (IOException e) {
            throw new IllegalStateException("Could not delete account " + name, e);
        }
        Account removed = accounts.remove(name);
        unindexRemoved(removed, List.of(), null);
        onDeleted.accept(new UserDeleted(name));
    }

    /**
     * Notification sent after account deletion.
     *
     * @param username login name of the deleted account
     */
    public record UserDeleted(String username) {
    }

    // --- Vaadin actions: check both the actor and the selected row at click time. ---

    private void requireAdmin() {
        CurrentUser.get().flatMap(this::findCurrent).filter(UserStore::canAdminister)
                .orElseThrow(() -> new RefusedException("users.not-admin"));
    }

    private User ownAccount(User expected) {
        return CurrentUser.get().flatMap(this::findCurrent)
                .filter(me -> me.accountId().equals(expected.accountId()))
                .orElseThrow(() -> new RefusedException("account.gone"));
    }

    synchronized void deleteOwnAccount(User user) {
        delete(ownAccount(user));
    }

    synchronized InviteToken inviteOwnDevice(User expected, Duration validity) {
        return invite(ownAccount(expected), validity);
    }

    synchronized void renameOwnPasskey(User expected, String registrationId, String label) {
        User user = ownAccount(expected);
        String name = label.strip();
        if (name.isEmpty() || name.length() > 64) {
            throw new RefusedException("account.name");
        }
        if (user.credentials().stream().noneMatch(c -> c.registrationId().equals(registrationId))) {
            throw new RefusedException("sign-in.unknown");
        }
        var updated = user.credentials().stream()
                .map(c -> c.registrationId().equals(registrationId) ? c.withLabel(name) : c).toList();
        save(user.withCredentials(updated), accounts.get(user.username()).invite());
    }

    synchronized void removeOwnPasskey(User expected, String registrationId) {
        User user = ownAccount(expected);
        User updated = user.withoutPasskey(registrationId);
        if (updated.credentials().size() != user.credentials().size()) {
            // A link made on the lost device must not allow it to enroll again.
            save(updated, null);
        }
    }

    synchronized void deleteAsAdmin(User user) {
        requireAdmin();
        delete(user);
    }

    synchronized void editAsAdmin(User user, String displayName, Set<String> roles) {
        requireAdmin();
        updateProfile(current(user).username(), displayName, roles);
    }

    synchronized InviteToken createAsAdmin(String name, String displayName, Set<String> roles, Duration validity) {
        requireAdmin();
        if (taken(name)) {
            throw new RefusedException("users.exists", name);
        }
        return invite(User.of(name, displayName, roles), validity);
    }

    synchronized InviteToken inviteAsAdmin(User user, Duration validity) {
        requireAdmin();
        return invite(current(user), validity);
    }

    synchronized InviteToken resetAsAdmin(User expected, Duration validity) {
        requireAdmin();
        User user = current(expected);
        if (isOnlyAdmin(user)) {
            throw new RefusedException("users.only-admin", user.username());
        }
        return invite(user.withCredentials(List.of()), validity);
    }

    // --- invites ---------------------------------------------------------

    /**
     * Issues a new link for an existing account, invalidating any earlier link.
     * Use {@link #updateProfile} to change the account before issuing the link.
     *
     * @param username    exact login name
     * @param displayName ignored, the stored display name is used
     * @param roles       ignored, the stored roles are used
     * @param validFor    lifetime of the link from now
     * @return the invitation including its secret
     * @throws RefusedException if the account is missing
     */
    public synchronized InviteToken createInvite(String username, String displayName, Set<String> roles, Duration validFor) {
        User user = find(username).orElseThrow(() -> new RefusedException("users.gone", username));
        return invite(user, validFor);
    }

    /**
     * Marks a matching invitation as used without enrolling a passkey.
     *
     * @param token invitation secret
     */
    public synchronized void consumeInvite(String token) {
        accountForInvite(token).ifPresent(account -> save(account.user(), account.invite().consumed()));
    }

    private InviteToken invite(User user, Duration validFor) {
        String token = newToken();
        var invite = new StoredInvite(tokenHash(token), Instant.now().plus(validFor), false);
        save(user, invite);
        return new Account(user, invite).link(token);
    }

    /**
     * Looks up the latest invitation. Check {@link InviteToken#valid()} before
     * accepting it, as expired and consumed invitations can still be found.
     *
     * @param token invitation secret
     * @return the matching invitation if it has not been replaced or removed
     */
    public Optional<InviteToken> findInvite(String token) {
        return accountForInvite(token).map(account -> account.link(token));
    }

    private Optional<Account> accountForInvite(String token) {
        String hash = tokenHash(token);
        return Optional.ofNullable(nameByTokenHash.get(hash)).map(accounts::get)
                .filter(account -> account.invite() != null && hash.equals(account.invite().tokenHash()));
    }

    private static String tokenHash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    // --- paths & IO ------------------------------------------------------

    /** {@return the directory containing the {@code users} subdirectory} */
    public Path root() {
        return root;
    }

    private Path userFile(String username) {
        return root.resolve("users").resolve(safe(username) + ".json");
    }

    private void save(User user, StoredInvite invite) {
        Path file = userFile(user.username());
        try {
            Files.createDirectories(file.getParent());
            Path temp = Files.createTempFile(file.getParent(), ".account-", ".tmp");
            try {
                Files.writeString(temp, MAPPER.writerWithDefaultPrettyPrinter()
                        .writeValueAsString(new StoredUser(user, invite)));
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Could not save account " + user.username(), e);
        }
        publish(user, invite);
    }

    private void publish(User user, StoredInvite invite) {
        String name = user.username();
        Account previous = accounts.get(name);
        user.credentials().forEach(c -> {
            nameByRegistration.put(c.registrationId(), name);
            nameByCredential.put(c.credentialId(), name);
        });
        if (invite != null) {
            nameByTokenHash.put(invite.tokenHash(), name);
        }
        accounts.put(name, new Account(user, invite));
        if (previous != null) {
            unindexRemoved(previous, user.credentials(), invite);
        }
    }

    private void unindexRemoved(Account previous, List<Credential> kept, StoredInvite invite) {
        for (Credential old : previous.user().credentials()) {
            if (kept.stream().noneMatch(c -> c.registrationId().equals(old.registrationId()))) {
                nameByRegistration.remove(old.registrationId());
                nameByCredential.remove(old.credentialId());
            }
        }
        if (previous.invite() != null && (invite == null || !invite.tokenHash().equals(previous.invite().tokenHash()))) {
            nameByTokenHash.remove(previous.invite().tokenHash());
        }
    }

    static String safe(String username) {
        return username.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private static String newToken() {
        var bytes = new byte[24];
        new java.security.SecureRandom().nextBytes(bytes);
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * A passkey matched by its WebAuthn credential ID.
     *
     * @param username   login name of its owner
     * @param credential enrolled passkey
     */
    public record Located(String username, Credential credential) {
    }
}
