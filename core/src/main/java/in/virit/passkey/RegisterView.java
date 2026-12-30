package in.virit.passkey;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.HasDynamicTitle;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.auth.AnonymousAllowed;

import org.vaadin.firitin.components.button.DefaultButton;

import java.util.Optional;

import static in.virit.passkey.Texts.text;

/**
 * The page an invited user opens from their registration link
 * ({@code /register#token=...}) to enroll their own passkey. The token is
 * validated server-side here so the invitee sees who the invitation is for, or a
 * clear message when the link is spent or expired.
 */
@AnonymousAllowed
@Route(value = "register", autoLayout = false)
public class RegisterView extends StandalonePage implements BeforeEnterObserver, HasDynamicTitle {

    /** Store used to resolve the link when the URL fragment arrives. */
    private final UserStore users;
    /** Header factory for valid and invalid invitation pages. */
    private final SignInHeader header;

    /**
     * Creates the invitation landing page.
     *
     * @param users  store for resolving the invitation
     * @param header factory for the application header
     */
    public RegisterView(UserStore users, SignInHeader header) {
        this.users = users;
        this.header = header;
    }

    @Override
    public void beforeEnter(BeforeEnterEvent event) {
        removeAll();
        PasskeyClient.linkParameter("token", this::showInvitation);
    }

    private void showInvitation(String token) {
        Optional<InviteToken> invite = users.findInvite(token).filter(InviteToken::valid);
        add(invite.map(i -> (PageCard) new InviteCard(header.create(), token, i))
                .orElseGet(() -> new InvalidCard(header.create())));
    }

    /** A valid invitation: show who it is for and enroll the passkey. */
    static class InviteCard extends PageCard {
        InviteCard(Component header, String token, InviteToken invite) {
            super(header, text("invitation.title"), text("invitation.intro", who(invite)));
            addContent(new RegisterButton(token, invite), new LoginView.InsecureConnectionWarning());
        }

        private static String who(InviteToken invite) {
            return invite.displayName() == null || invite.displayName().isBlank()
                    ? invite.username() : invite.displayName() + " (" + invite.username() + ")";
        }

        /** Runs the registration ceremony against the invite-gated endpoints, then signs in. */
        static class RegisterButton extends DefaultButton {
            RegisterButton(String token, InviteToken invite) {
                super(text("invitation.button"), e -> PasskeyClient.register(
                                invite.username(), invite.displayName(), null, token)
                        .whenComplete((ok, err) -> {
                            UI ui = UI.getCurrent();
                            ui.access(() -> {
                                if (Boolean.TRUE.equals(ok)) {
                                    ui.getPage().setLocation("/");
                                } else {
                                    Notification.show(text("invitation.failed"),
                                            6000, Notification.Position.MIDDLE);
                                }
                            });
                        }));
                setWidthFull();
            }
        }
    }

    /** A missing, spent or expired link. */
    static class InvalidCard extends PageCard {
        InvalidCard(Component header) {
            super(header, text("invitation.invalid.title"), text("invitation.invalid.text"));
        }
    }

    @Override
    public String getPageTitle() {
        return text("invitation.title");
    }
}
