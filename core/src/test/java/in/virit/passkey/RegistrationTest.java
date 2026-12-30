package in.virit.passkey;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Who gets to register a passkey, whatever the platform. */
class RegistrationTest {

    private UserStore users;
    private Path dir;

    @BeforeEach
    void freshStore(@TempDir Path dir) {
        this.dir = dir;
        users = new UserStore(dir, deleted -> {
        });
    }

    @Test
    void onlyOneBecomesTheFirstAdministrator() {
        var registration = registration(true, false);
        // Both were given a challenge before either answered
        registration.begin(named("ada"));
        registration.begin(named("eve"));

        assertTrue(registration.complete(named("ada"), credential("a")).isAdmin());
        assertThrows(RefusedException.class, () -> registration.complete(named("eve"), credential("e")));
        assertTrue(users.find("eve").isEmpty());
    }

    @Test
    void setupAndInvitationLinksLastOneDay() {
        assertEquals(Duration.ofHours(24), InviteButton.DEFAULT_VALIDITY);
        var now = new AtomicReference<>(Instant.EPOCH);
        var setup = new SetupCode(settings(true, false), now::get);
        now.set(Instant.EPOCH.plus(Duration.ofHours(24)).minusMillis(1));
        assertTrue(setup.matches("ABCD-1234"));
        now.set(Instant.EPOCH.plus(Duration.ofHours(24)));
        assertFalse(setup.matches("ABCD-1234"));
        setup.announce();
        assertFalse(setup.matches("ABCD-1234"));
    }

    @Test
    void theFirstAdministratorNeedsTheSetupCode() {
        var registration = registration(true, false);
        for (String wrong : new String[]{null, "", "ABCD-1235"}) {
            var request = new Registration.Request(null, "eve", null, wrong);
            assertThrows(RefusedException.class, () -> registration.begin(request));
            assertThrows(RefusedException.class, () -> registration.complete(request, credential("e")));
        }
        // As typed by hand
        assertEquals("ada", registration.begin(new Registration.Request(null, "ada", null, " abcd1234")).username());
    }

    @Test
    void anInvitationIsForItsOwnAccountAndWorksOnce() {
        users.ensureUser("bob", "Bob", Set.of("user"));
        String token = users.createInvite("bob", "Bob", Set.of("user"), Duration.ofDays(1)).token();
        var registration = registration(true, false);
        var asSomeoneElse = new Registration.Request(token, "ada", "Ada", null);

        assertEquals("bob", registration.begin(asSomeoneElse).username());
        assertEquals("bob", registration.complete(asSomeoneElse, credential("b")).username());
        assertThrows(RefusedException.class,
                () -> registration.complete(asSomeoneElse, credential("again")));
    }

    @Test
    void failedRegistrationLeavesNoHalfWrittenAccountOrSpentLink() throws Exception {
        var registration = registration(true, false);
        users.ensureUser("bob", "Bob", Set.of("user"));
        String token = users.createInvite("bob", "Bob", Set.of("user"), Duration.ofDays(1)).token();
        var request = new Registration.Request(token, null, null, null);
        registration.begin(request);
        Path file = dir.resolve("users/bob.json");
        Path backup = Files.move(file, dir.resolve("original"));
        Files.createDirectory(file); // atomic replacement must fail, even as root
        assertThrows(IllegalStateException.class, () -> registration.complete(request, credential("b")));
        assertTrue(users.findByCredentialId("b").isEmpty());
        assertTrue(users.findInvite(token).orElseThrow().valid());
        Files.delete(file);
        Files.move(backup, file);
        try (var files = Files.list(file.getParent())) {
            assertEquals(List.of(file), files.toList());
        }
        registration.complete(request, credential("b"));
        var reloaded = new UserStore(dir, ignored -> {});
        assertTrue(reloaded.findByCredentialId("b").isPresent());
        assertTrue(reloaded.findInvite(token).orElseThrow().used());
    }

    @Test
    void concurrentRegistrationsShareTheStoreLock() throws Exception {
        users.ensureUser("bob", "Bob", Set.of("user"));
        String token = users.createInvite("bob", "Bob", Set.of("user"), Duration.ofDays(1)).token();
        var request = new Registration.Request(token, null, null, null);
        var ready = new CyclicBarrier(2);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            Callable<Boolean> attempt = () -> {
                var registration = registration(true, false);
                registration.begin(request);
                ready.await(5, TimeUnit.SECONDS);
                try {
                    registration.complete(request, credential(UUID.randomUUID().toString()));
                    return true;
                } catch (RefusedException refused) {
                    return false;
                }
            };
            var results = pool.invokeAll(List.of(attempt, attempt));
            assertNotEquals(results.getFirst().get(), results.getLast().get());
        }
        assertEquals(1, users.find("bob").orElseThrow().credentials().size());
    }

    @Test
    void aNameIsClaimedOnceWhateverItsCase() {
        var registration = registration(true, true);
        assertEquals(Set.of("user"), registration.complete(named("ada"), credential("a")).roles());
        assertThrows(RefusedException.class, () -> registration.begin(named("ADA")));
    }

    @Test
    void someNamesAreRefused() {
        var registration = registration(true, true);
        for (String name : new String[]{null, "", "../ada", "a b", "anonymousUser", "x".repeat(33)}) {
            assertThrows(RefusedException.class, () -> registration.begin(named(name)), name);
        }
    }

    @Test
    void theDisplayNameGivenWithTheChallengeIsKept() {
        var registration = registration(true, false);
        registration.begin(new Registration.Request(null, "ada", "Ada Lovelace", "ABCD-1234"));
        assertEquals("Ada Lovelace", registration.complete(named("ada"), credential("a")).displayName());
    }

    @Test
    void nobodyRegistersWhenSignInIsOff() {
        assertThrows(RefusedException.class, () -> registration(false, false).begin(named("ada")));
    }

    private Registration registration(boolean enabled, boolean open) {
        return new Registration(new AuthConfig(settings(enabled, open), users), users);
    }

    private PasskeySettings settings(boolean enabled, boolean open) {
        return new PasskeySettings(enabled, open, 500, Optional.empty(),
                ViewAccess.DefaultAccess.SIGNED_IN, List.of(), Optional.empty(), Optional.empty(), Optional.empty(), dir,
                "http://localhost", Optional.of("ABCD-1234"));
    }

    private static Registration.Request named(String username) {
        return new Registration.Request(null, username, null, "ABCD-1234");
    }

    private static Credential credential(String id) {
        return new Credential(id, new byte[]{1}, -7L, 0L, new UUID(0, 0), "Passkey", Instant.now(), null);
    }
}
