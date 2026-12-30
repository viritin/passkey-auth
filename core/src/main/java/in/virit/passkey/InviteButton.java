package in.virit.passkey;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.clipboard.Clipboard;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.component.webshare.ShareContent;
import com.vaadin.flow.component.webshare.WebShare;
import com.vaadin.flow.component.webshare.WebShareSupport;

import java.time.Duration;
import java.time.Instant;

import static in.virit.passkey.Texts.text;

/**
 * A button that mints a single-use registration link for a {@link User} and hands
 * it over the OS share sheet (Web Share API), with copy-to-clipboard as the
 * fallback where sharing is unavailable. All of the invite plumbing — token
 * creation, resolving the absolute URL, the share/copy dialog — is hidden here so
 * callers just drop it next to a user.
 */
public class InviteButton extends Button {

    /** How long a freshly minted invitation stays valid. */
    public static final Duration DEFAULT_VALIDITY = Duration.ofDays(1);

    /**
     * Creates a button for administrators to issue a link with {@link #DEFAULT_VALIDITY}.
     *
     * @param user    account to invite
     * @param users   store that issues the invitation
     * @param appName application name shown when sharing the link
     */
    public InviteButton(User user, UserStore users, String appName) {
        super(text("invite.button"), VaadinIcon.SHARE.create());
        addClickListener(e -> offer(user, users, DEFAULT_VALIDITY, appName));
    }

    /**
     * Checks administrator access and offers a new invitation in a sharing dialog.
     *
     * @param user     account to invite
     * @param users    store that issues the invitation
     * @param validity lifetime of the new link
     * @param appName  application name shown when sharing the link
     */
    public static void offer(User user, UserStore users, Duration validity, String appName) {
        try {
            showInvite(users.inviteAsAdmin(user, validity), appName);
        } catch (IllegalStateException refused) {
            Notification.show(refused.getLocalizedMessage());
        }
    }

    static void showOwnLink(InviteToken invite) {
        showInvite(invite, null);
    }

    static void showInvite(InviteToken invite, String appName) {
        // The absolute URL needs the browser's location; fetch it, then show the dialog.
        UI.getCurrent().getPage().fetchCurrentURL(url -> {
            String link = url.getProtocol() + "://" + url.getAuthority() + "/register#token=" + invite.token();
            new InviteDialog(invite.username(), link, invite.expiry(), appName).open();
        });
    }

    /** The link, a share button (armed for the user gesture) and a copy fallback. */
    private static class InviteDialog extends Dialog {
        InviteDialog(String username, String link, Instant expiry, String appName) {
            boolean own = appName == null;
            setHeaderTitle(own ? text("account.add") : text("invite.title", username));
            var field = new LinkField(link);
            String until = Texts.dateAndTime(expiry);
            add(new ContentColumn(new Paragraph(own ? text("account.link", until)
                    : text("invite.text", username, until)), field));
            getFooter().add(new CopyButton(link, field),
                    new ShareButton(link, appName),
                    new Button(text("close"), e -> close()));
        }

        static class LinkField extends TextField {
            LinkField(String link) {
                setValue(link);
                setReadOnly(true);
                setWidthFull();
            }
        }

        /** Copies the link and says so; where the browser refuses, selects it for copying by hand. */
        static class CopyButton extends Button {
            CopyButton(String link, LinkField field) {
                super(text("invite.copy"), VaadinIcon.COPY.create());
                Clipboard.onClick(this).writeText(link,
                        copied -> Notification.show(text("invite.copied")),
                        error -> {
                            field.focus();
                            field.getElement().executeJs("this.inputElement.select()");
                            Notification.show(text("invite.copy-refused"));
                        });
            }
        }

        /**
         * Opens the native share sheet; hidden in browsers without one, such as
         * Firefox on a desktop. Web Share must fire within the click's
         * user-gesture window, so the button is armed here at construction.
         */
        static class ShareButton extends Button {
            ShareButton(String link, String appName) {
                super(text("invite.share"), VaadinIcon.SHARE.create());
                addThemeVariants(ButtonVariant.LUMO_PRIMARY);
                WebShare.onClick(this).share(ShareContent.create()
                        .title(appName == null ? text("account.add") : text("invite.share.title", appName))
                        .text(appName == null ? text("account.add") : text("invite.share.text", appName))
                        .url(link));
                bindVisible(WebShare.supportSignal().map(support -> support != WebShareSupport.UNSUPPORTED));
            }
        }
    }
}
