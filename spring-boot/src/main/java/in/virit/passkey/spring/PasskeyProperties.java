package in.virit.passkey.spring;

import in.virit.passkey.PasskeySettings;
import in.virit.passkey.ViewAccess;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * Spring Boot bindings for the {@code passkey.*} properties in {@link PasskeySettings}.
 *
 * @param enabled          whether to enable passkey authentication
 * @param openRegistration whether visitors may create ordinary accounts
 * @param maxUsers         account limit for open registration
 * @param accountRetention lifetime from first enrollment, or {@code null} to keep accounts
 * @param defaultAccess    policy for views without an access annotation
 * @param roles            application roles offered to administrators
 * @param appName          application name for sign-in and invitations
 * @param appIcon          icon URL or Vaadin icon name for sign-in
 * @param language         language code or {@code ui} to follow the UI locale
 * @param usersDir         directory for accounts, passkeys and invitations
 * @param origin           public URL such as {@code https://app.example.org}, defaulting to localhost for development
 * @param setupCode        first administrator's code, or {@code null} to generate one at startup
 */
@ConfigurationProperties("passkey")
public record PasskeyProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("false") boolean openRegistration,
        @DefaultValue("500") int maxUsers,
        Duration accountRetention,
        @DefaultValue("signed-in") ViewAccess.DefaultAccess defaultAccess,
        @DefaultValue List<String> roles,
        String appName,
        String appIcon,
        String language,
        @DefaultValue("passkey-users") Path usersDir,
        @DefaultValue("http://localhost:${server.port:8080}") String origin,
        String setupCode) {

    PasskeySettings settings() {
        return new PasskeySettings(enabled, openRegistration, maxUsers, Optional.ofNullable(accountRetention),
                defaultAccess, roles, Optional.ofNullable(appName), Optional.ofNullable(appIcon),
                Optional.ofNullable(language), usersDir, origin, Optional.ofNullable(setupCode));
    }
}
