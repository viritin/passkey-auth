package in.virit.passkey.quarkus;

import in.virit.passkey.UserStore;
import io.quarkus.security.identity.AuthenticationRequestContext;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.SecurityIdentityAugmentor;
import io.quarkus.security.runtime.QuarkusPrincipal;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import io.quarkus.security.webauthn.WebAuthnAuthenticationMechanism;
import io.quarkus.vertx.http.runtime.security.HttpAuthenticationMechanism;
import io.quarkus.vertx.http.runtime.security.HttpSecurityPolicy;
import io.quarkus.vertx.http.runtime.security.HttpSecurityUtils;
import io.smallrye.mutiny.Uni;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.Map;

/**
 * WebAuthn renews its encrypted cookie with the principal's name after identity
 * augmentation. Keep the opaque id until then and expose the username to the
 * application in the subsequent HTTP authorization phase.
 */
@ApplicationScoped
public class PasskeyIdentity implements SecurityIdentityAugmentor, HttpSecurityPolicy {

    /** Creates the CDI bean that resolves passkey sessions for HTTP authorization. */
    public PasskeyIdentity() {
    }

    static final String REGISTRATION_ID = PasskeyIdentity.class.getName() + ".registrationId";
    private static final String USERNAME = PasskeyIdentity.class.getName() + ".username";

    @Inject
    UserStore users;

    @Override
    public Uni<SecurityIdentity> augment(SecurityIdentity identity, AuthenticationRequestContext context) {
        return Uni.createFrom().item(identity);
    }

    @Override
    public Uni<SecurityIdentity> augment(SecurityIdentity identity, AuthenticationRequestContext context,
                                         Map<String, Object> attributes) {
        RoutingContext routing = HttpSecurityUtils.getRoutingContextAttribute(attributes);
        if (identity.isAnonymous() || routing == null || !(routing.get(HttpAuthenticationMechanism.class.getName())
                instanceof WebAuthnAuthenticationMechanism)) {
            return Uni.createFrom().item(identity);
        }
        String id = identity.getPrincipal().getName();
        var user = users.findByRegistrationId(id);
        if (user.isEmpty()) {
            // An empty role set alone still satisfies @Authenticated.
            return Uni.createFrom().item(QuarkusSecurityIdentity.builder()
                    .setAnonymous(true).setPrincipal(new QuarkusPrincipal("")).build());
        }
        return Uni.createFrom().item(QuarkusSecurityIdentity.builder(identity)
                .addAttribute(REGISTRATION_ID, id).addAttribute(USERNAME, user.get().username()).build());
    }

    @Override
    public Uni<CheckResult> checkPermission(RoutingContext request, Uni<SecurityIdentity> identity,
                                             AuthorizationRequestContext context) {
        return identity.map(current -> {
            String name = current.getAttribute(USERNAME);
            return name == null ? CheckResult.PERMIT : new CheckResult(true,
                    QuarkusSecurityIdentity.builder(current).setPrincipal(new QuarkusPrincipal(name)).build());
        });
    }
}
