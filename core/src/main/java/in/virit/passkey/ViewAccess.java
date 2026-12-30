package in.virit.passkey;

import com.vaadin.flow.router.AccessDeniedException;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.server.ServiceInitEvent;
import com.vaadin.flow.server.auth.AccessAnnotationChecker;
import com.vaadin.flow.server.auth.AnonymousAllowed;
import in.virit.passkey.CurrentUser.AuthUser;
import in.virit.passkey.PasskeyPlatform.Visitor;
import jakarta.annotation.security.DenyAll;
import jakarta.annotation.security.PermitAll;
import jakarta.annotation.security.RolesAllowed;

import java.lang.reflect.AnnotatedElement;
import java.security.Principal;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The gate in front of every view, driven by the standard annotations:
 * {@link AnonymousAllowed} for anyone, {@link PermitAll} for anyone signed in,
 * {@link RolesAllowed} for people with one of the roles and {@link DenyAll} for
 * nobody. A view without any of them follows {@code passkey.default-access}.
 * <p>
 * It listens to the navigation of each UI, so it also covers views outside the
 * application's layout. The application only asks {@link #inMenu} when it builds
 * its menu. With {@code passkey.enabled=false} the annotations are not
 * enforced; only the account views of this library, pointless then, are closed.
 */
public class ViewAccess {

    /** Who may open a view that carries no access annotation. */
    public enum DefaultAccess {
        /** Require an authenticated account. */
        SIGNED_IN,
        /** Allow anonymous visitors. */
        PUBLIC
    }

    private final AccessAnnotationChecker annotations = new AccessAnnotationChecker();

    private final AuthConfig auth;
    private final UserStore users;
    private final PasskeyPlatform platform;

    /**
     * Creates the navigation guard.
     *
     * @param auth     default access policy and authentication settings
     * @param users    store for checking current passkeys and roles
     * @param platform provider of the request identity
     */
    public ViewAccess(AuthConfig auth, UserStore users, PasskeyPlatform platform) {
        this.auth = auth;
        this.users = users;
        this.platform = platform;
    }

    /**
     * Installs the navigation guard when Vaadin starts.
     *
     * @param event initialization event for the Vaadin service
     */
    public void install(ServiceInitEvent event) {
        event.getSource().addUIInitListener(init -> {
            Texts.init(init.getUI(), auth.language());
            init.getUI().addBeforeEnterListener(this::beforeEnter);
        });
    }

    private void beforeEnter(BeforeEnterEvent event) {
        Class<?> view = event.getNavigationTarget();
        if (!auth.authEnabled()) {
            if (needsAccounts(view)) {
                event.rerouteTo("");
            }
            return;
        }
        refreshCurrentUser();
        if (event.isErrorEvent() || allowed(view)) {
            return;
        }
        if (CurrentUser.get().isEmpty()) {
            LoginView.rerouteToSignIn(event);
        } else {
            event.rerouteToError(AccessDeniedException.class);
        }
    }

    /**
     * Checks the access annotations on the target view or applies the default policy.
     *
     * @param view navigation target class
     * @return whether the current visitor may open the view
     */
    public boolean allowed(Class<?> view) {
        if (!auth.authEnabled()) {
            return !needsAccounts(view);
        }
        Optional<User> user = CurrentUser.get().flatMap(users::findCurrent);
        if (!isAnnotated(view)) {
            return auth.defaultAccess() == DefaultAccess.PUBLIC || user.isPresent();
        }
        Principal principal = user.map(u -> (Principal) u::username).orElse(null);
        return annotations.hasAccess(view, principal, role -> user.map(u -> u.roles().contains(role)).orElse(false));
    }

    /** {@return whether the visitor has the user role or authentication is disabled} */
    public boolean signedIn() {
        return hasRole(User.USER);
    }

    /**
     * Checks current roles against the enrollment used to sign in. Repeat the check
     * when performing an action, as permissions may have changed since rendering.
     *
     * @param role required role
     * @return whether the visitor has the role or authentication is disabled
     */
    public boolean hasRole(String role) {
        return !auth.authEnabled() || CurrentUser.get().flatMap(users::findCurrent)
                .filter(user -> user.roles().contains(role)).isPresent();
    }

    /**
     * Checks the current roles by username for an HTTP request, for example when
     * serving files outside Vaadin navigation.
     *
     * @param principal authenticated request principal, or {@code null} for an anonymous request
     * @param role      required role
     * @return whether the named account has the role or authentication is disabled
     */
    public boolean hasRole(Principal principal, String role) {
        return !auth.authEnabled() || principal != null && principal.getName() != null
                && users.rolesFor(principal.getName()).contains(role);
    }

    /**
     * Filters the sign-in and sign-out entries according to the current session.
     *
     * @param view navigation target class
     * @return whether to include the view in the navigation menu
     */
    public boolean inMenu(Class<?> view) {
        if (view == RegisterView.class) {
            return false; // only through an invitation link
        }
        if (view == LoginView.class) {
            return auth.authEnabled() && CurrentUser.get().isEmpty();
        }
        if (view == LogoutView.class) {
            return auth.authEnabled() && CurrentUser.get().isPresent();
        }
        return allowed(view);
    }

    /**
     * Localizes menu entries for the built-in views.
     *
     * @param view        navigation target class
     * @param defaultText label supplied by the application
     * @return the localized label or the supplied text for an application view
     */
    public String menuText(Class<?> view, String defaultText) {
        String key = view == LoginView.class ? "menu.sign-in" : view == LogoutView.class ? "menu.sign-out"
                : view == UsersView.class ? "menu.users" : view == AccountView.class ? "menu.account" : null;
        return key == null ? defaultText : Texts.text(key);
    }

    private static boolean needsAccounts(Class<?> view) {
        return view == UsersView.class || view == AccountView.class;
    }

    private boolean isAnnotated(Class<?> view) {
        AnnotatedElement target = annotations.getSecurityTarget(view);
        return Stream.of(AnonymousAllowed.class, PermitAll.class, RolesAllowed.class, DenyAll.class)
                .anyMatch(target::isAnnotationPresent);
    }

    /**
     * Brings {@link CurrentUser} up to date. Who it is comes from the platform,
     * when it can tell; otherwise the session's user stays. What they may do is
     * read from the store every time, so changed roles and removed accounts take
     * effect on the next navigation.
     */
    private void refreshCurrentUser() {
        Optional<String> registrationId = switch (platform.visitor()) {
            case Visitor.SignedIn(String id) -> Optional.ofNullable(id);
            case Visitor.Anonymous() -> Optional.empty();
            case Visitor.Unknown() -> CurrentUser.get().map(AuthUser::registrationId);
        };
        // A sign-in can outlive its account; without a user it counts as signed out
        registrationId.flatMap(id -> users.findByRegistrationId(id)
                        .map(user -> new AuthUser(user.username(), user.roles(), id)))
                .ifPresentOrElse(CurrentUser::set, CurrentUser::clear);
    }
}
