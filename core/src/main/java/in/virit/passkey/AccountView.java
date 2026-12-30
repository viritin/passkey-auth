package in.virit.passkey;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.card.Card;
import com.vaadin.flow.component.confirmdialog.ConfirmDialog;
import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.router.HasDynamicTitle;
import com.vaadin.flow.router.Menu;
import com.vaadin.flow.router.Route;
import jakarta.annotation.security.PermitAll;

import static in.virit.passkey.Texts.text;

/**
 * The signed-in user's own details: who they are, their passkeys, when the
 * account goes if accounts expire, and a way to delete it now.
 */
@PermitAll
@Route("account")
@Menu(title = "My account", icon = "vaadin:user", order = 89)
public class AccountView extends VerticalLayout implements HasDynamicTitle {

    /** Store that rechecks account ownership on each action. */
    private final UserStore users;
    /** Sign-out endpoint used when the current enrollment is removed. */
    private final PasskeyPlatform platform;

    /**
     * Shows the signed-in user their account and passkeys.
     *
     * @param users    store for the current account
     * @param expiry   service for displaying the account expiry time
     * @param platform framework endpoints for sign-out
     */
    public AccountView(UserStore users, AccountExpiry expiry, PasskeyPlatform platform) {
        this.users = users;
        this.platform = platform;
        add(new H1(text("menu.account")));
        CurrentUser.get().flatMap(users::findCurrent).ifPresentOrElse(user -> add(
                new ProfileCard(user),
                new PasskeysCard(user),
                new DeleteCard(user, expiry)),
                () -> add(new Paragraph(text("account.gone"))));
    }

    /** The username, and the display name when it says something more. */
    static class ProfileCard extends Card {
        ProfileCard(User user) {
            setTitle(user.username());
            String displayName = user.displayName();
            if (displayName != null && !displayName.isBlank() && !displayName.equals(user.username())) {
                setSubtitle(new Paragraph(displayName));
            }
            setWidthFull();
        }
    }

    /** Actions are always checked against the session and the current account on the server. */
    class PasskeysCard extends Card {
        PasskeysCard(User user) {
            setTitle(text("users.passkeys"));
            setWidthFull();
            add(new Paragraph(text("account.passkeys.text")));
            for (Credential credential : user.credentials()) {
                add(new PasskeyRow(user, credential));
            }
            var addPasskey = new Button(text("account.add"), VaadinIcon.PLUS.create(), e -> change(() ->
                    InviteButton.showOwnLink(users.inviteOwnDevice(user, InviteButton.DEFAULT_VALIDITY))));
            addPasskey.getStyle().setMarginTop(".5rem");
            add(addPasskey);
        }

        class PasskeyRow extends HorizontalLayout {
            PasskeyRow(User user, Credential credential) {
                String id = credential.registrationId();
                boolean current = CurrentUser.get().map(me -> id.equals(me.registrationId())).orElse(false);
                var name = new TextField(text("account.name"));
                name.setValue(credential.label() == null ? "" : credential.label());
                name.setMaxLength(64);
                name.setRequired(true);
                var save = new Button(text("save"), e -> change(() -> {
                    if (name.getValue().isBlank()) {
                        name.setInvalid(true);
                        return;
                    }
                    users.renameOwnPasskey(user, id, name.getValue());
                    name.setValue(name.getValue().strip());
                    name.setHelperText(text("account.saved"));
                }));
                name.addValueChangeListener(e -> name.setHelperText(""));
                var remove = new Button(text("account.remove"), VaadinIcon.TRASH.create(), e -> {
                    String label = name.getValue().isBlank() ? Texts.dateAndTime(credential.createdAt()) : name.getValue();
                    var dialog = new ConfirmDialog(text("account.remove.title", label),
                            text("account.remove.text"), text("account.remove"), confirmed -> change(() -> {
                        users.removeOwnPasskey(user, id);
                        if (current) {
                            signOut();
                        } else {
                            UI.getCurrent().getPage().reload();
                        }
                    }));
                    dialog.setCancelable(true);
                    dialog.setCancelText(text("cancel"));
                    dialog.setConfirmButtonTheme("error primary");
                    dialog.open();
                });
                remove.addThemeVariants(ButtonVariant.LUMO_ERROR, ButtonVariant.LUMO_TERTIARY);
                if (user.credentials().size() == 1) {
                    remove.setEnabled(false);
                    remove.setTooltipText(text("account.last"));
                }
                setWrap(true);
                setDefaultVerticalComponentAlignment(Alignment.BASELINE);
                add(name, save, remove, new Span(text("account.passkey", Texts.dateAndTime(credential.createdAt()))));
                if (current) {
                    add(new Span(text("account.current")));
                }
            }
        }
    }

    private void change(Runnable action) {
        try {
            action.run();
        } catch (IllegalStateException refused) {
            Notification.show(refused.getLocalizedMessage());
        }
    }

    private void signOut() {
        CurrentUser.clear();
        UI.getCurrent().getPage().setLocation(platform.endpoints().signOut());
    }

    /** When the account goes on its own, and deleting it now. */
    class DeleteCard extends Card {
        DeleteCard(User user, AccountExpiry expiry) {
            setTitle(text("account.delete.title"));
            setWidthFull();
            if (users.isOnlyAdmin(user)) {
                add(new Paragraph(text("account.delete.only-admin")));
                return;
            }
            add(new Paragraph(expiry.expiresAt(user)
                    .map(at -> text("account.delete.on", Texts.dateAndTime(at)))
                    .orElseGet(() -> text("account.delete.text"))));
            add(new DeleteButton(user));
            add(new Paragraph(text("account.delete.keeps")));
        }

        class DeleteConfirmation extends ConfirmDialog {
            DeleteConfirmation(User user) {
                super(text("account.delete.confirm.title"),
                        text("account.delete.confirm.text", user.username()),
                        text("account.delete.confirm.button"), confirmed -> change(() -> {
                    users.deleteOwnAccount(user);
                    signOut();
                }));
                setCancelable(true);
                setCancelText(text("cancel"));
                setConfirmButtonTheme("error primary");
            }
        }

        class DeleteButton extends Button {
            DeleteButton(User user) {
                super(text("account.delete.button"), VaadinIcon.TRASH.create(), e -> new DeleteConfirmation(user).open());
                addThemeVariants(ButtonVariant.LUMO_ERROR);
            }
        }
    }

    @Override
    public String getPageTitle() {
        return text("menu.account");
    }
}
