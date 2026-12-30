package in.virit.passkey;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * Proves that the first administrator has access to the server: the code is only in
 * its log. Without it, whoever finds a new application first would own it. A new one
 * is made at each start, unless the settings fix it.
 */
class SetupCode {

    private static final Logger LOG = LoggerFactory.getLogger(SetupCode.class);

    /** The fragment parameter of the sign-in page that fills the code in. */
    static final String PARAMETER = "setup";

    /** Without the letters and digits that are easily mistaken for each other. */
    private static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

    private final Supplier<Instant> clock;
    private Instant expires;
    private String code;
    private final String origin;
    private boolean announced;

    SetupCode(PasskeySettings settings) {
        this(settings, Instant::now);
    }

    SetupCode(PasskeySettings settings, Supplier<Instant> clock) {
        this.clock = clock;
        this.expires = clock.get().plus(Duration.ofDays(1));
        this.code = settings.setupCode().filter(fixed -> !normalized(fixed).isEmpty()).orElseGet(SetupCode::random);
        this.origin = settings.origin().replaceFirst("/+$", "");
    }

    /** A visit to the setup page after expiry issues a fresh random code. */
    synchronized void announce() {
        if (!clock.get().isBefore(expires)) {
            code = random();
            expires = clock.get().plus(Duration.ofDays(1));
            announced = false;
        }
        if (!announced) {
            announced = true;
            LOG.warn("""
                    

                    There is no administrator yet. To register the first one, open
                        {}/login#{}={}
                    or enter the setup code {} on the sign-in page.
                    """, origin, PARAMETER, URLEncoder.encode(code, StandardCharsets.UTF_8), code);
        }
    }

    synchronized boolean matches(String given) {
        return given != null && clock.get().isBefore(expires) && MessageDigest.isEqual(bytes(code), bytes(given));
    }

    private static byte[] bytes(String code) {
        return normalized(code).getBytes(StandardCharsets.UTF_8);
    }

    /** Typed by hand, so case, spaces and dashes do not matter. */
    private static String normalized(String code) {
        return code.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
    }

    private static String random() {
        var random = new SecureRandom();
        var code = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            if (i > 0 && i % 4 == 0) {
                code.append('-');
            }
            code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }
}
