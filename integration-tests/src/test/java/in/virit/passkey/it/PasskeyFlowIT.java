package in.virit.passkey.it;

import com.google.gson.JsonObject;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.CDPSession;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.AriaRole;
import in.virit.passkey.it.DemoApp.Platform;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The same story against each platform, in a real browser with virtual
 * authenticators: whatever differs underneath, people should not notice.
 */
class PasskeyFlowIT {

    private static Playwright playwright;
    private static Browser browser;

    @BeforeAll
    static void launch() {
        playwright = Playwright.create();
        browser = playwright.chromium().launch();
    }

    @AfterAll
    static void quit() {
        playwright.close();
    }

    @ParameterizedTest
    @EnumSource
    void firstAdministratorInvitesAMemberAndChangesTheirRole(Platform platform, @TempDir Path users) throws Exception {
        try (var app = new DemoApp(platform, users)) {
            Page ada = newDevice();

            // A visitor reads, but is asked to sign in for more, and returned to where they were going
            ada.navigate(app.address.toString());
            assertThat(ada.getByText("to write a message")).isVisible();
            assertMenu(ada, "Guestbook", "Sign in");
            assertNeedsSignIn(ada, "/api/messages/count");
            ada.navigate(app.at("members").toString());
            ada.locator("#first-admin-username input").fill("ada");
            ada.locator("#first-admin-create").click();
            assertThat(ada.getByText("Not the setup code.")).isVisible();
            assertEquals(400, status(ada, "/passkey/register-options?username=ada"));
            ada.locator("#first-admin-setup-code input").fill(app.setupLink().replaceFirst(".*=", ""));
            ada.locator("#first-admin-setup-code input").press("Enter");
            assertHeading(ada, "Members only");
            assertMenu(ada, "Guestbook", "Members", "Users", "My account", "Sign out");
            assertEquals(200, status(ada, "/api/messages/count"));

            // Nobody else becomes an administrator that way
            Page bob = newDevice();
            bob.navigate(app.at("login").toString());
            assertThat(bob.locator("#sign-in-passkey")).isVisible();
            // The application's name and icon, from its settings
            assertThat(bob.getByText("Guestbook", new Page.GetByTextOptions().setExact(true))).isVisible();
            assertThat(bob.locator("vaadin-icon[icon='vaadin:book']")).isVisible();
            assertThat(bob.getByText("the same way you unlock your device")).isVisible();
            assertThat(bob.getByText("First time here? Ask for an invitation link.")).isVisible();
            // localhost counts as a secure connection
            assertThat(bob.getByText("without a secure connection")).isHidden();
            assertEquals(400, status(bob, "/passkey/register-options?username=bob"));

            ada.navigate(app.at("users").toString());
            assertThat(ada.getByRole(AriaRole.BUTTON, named("Create user & invite link"))).isDisabled();
            ada.getByLabel("Username").fill("bob");
            // Enter elsewhere on the page is not for the form
            ada.getByRole(AriaRole.BUTTON, named("Edit ada")).press("Enter");
            ada.getByRole(AriaRole.BUTTON, named("Cancel")).press("Enter");
            assertThat(ada.getByRole(AriaRole.BUTTON, named("Edit bob"))).hasCount(0);
            ada.getByLabel("Username").press("Enter");
            String invitation = ada.locator("vaadin-dialog input[readonly]").inputValue();
            ada.getByRole(AriaRole.BUTTON, named("Close")).click();
            assertThat(ada.getByRole(AriaRole.BUTTON, named("Create user & invite link"))).isDisabled();
            assertPasskeyCounts(ada, 1, 1);

            assertTrue(invitation.contains("/register#token="));
            bob.navigate(invitation);
            assertThat(bob.getByRole(AriaRole.BUTTON, named("Create my passkey"))).isVisible();
            bob.keyboard().press("Enter");
            assertHeading(bob, "Guestbook");
            assertMenu(bob, "Guestbook", "Members", "My account", "Sign out");
            // Bob's new passkey shows when Ada chooses the view again
            menuItem(ada, "Users").click();
            assertPasskeyCounts(ada, 2, 0);
            bob.getByLabel("Your message").fill("Hello");
            bob.getByLabel("Your message").blur();
            bob.getByRole(AriaRole.BUTTON, named("Send")).click();
            assertThat(bob.getByText("bob: Hello")).isVisible();

            // The link worked once
            Page eve = newDevice();
            eve.navigate(invitation);
            assertHeading(eve, "Link not valid");

            // A new role applies without signing in again, to views and endpoints alike
            assertEquals(403, status(bob, "/api/messages/authors"));
            bob.navigate(app.at("moderation").toString());
            assertThat(bob.getByRole(AriaRole.BUTTON, named("Remove all messages"))).hasCount(0);
            ada.getByRole(AriaRole.BUTTON, named("Edit bob")).click();
            ada.locator("vaadin-dialog").getByLabel("moderator").check();
            ada.locator("vaadin-dialog").getByLabel("Display name").fill("Bob");
            ada.locator("vaadin-dialog").getByLabel("Display name").press("Enter");
            assertThat(ada.locator("vaadin-grid").getByText("Bob", new Locator.GetByTextOptions().setExact(true))).isVisible();
            assertThat(ada.locator("vaadin-dialog").getByLabel("moderator")).hasCount(0);
            assertEquals(200, status(bob, "/api/messages/authors"));
            bob.navigate(app.at("moderation").toString());
            assertHeading(bob, "Moderation");

            // Out, and in again with the passkey alone
            menuItem(bob, "Sign out").click();
            assertMenu(bob, "Guestbook", "Sign in");
            assertNeedsSignIn(bob, "/api/messages/count");
            menuItem(bob, "Sign in").click();
            assertThat(bob.locator("#sign-in-passkey")).isVisible();
            bob.keyboard().press("Enter");
            assertMenu(bob, "Guestbook", "Members", "Moderation", "My account", "Sign out");

            // A removed account is out at once
            ada.getByRole(AriaRole.BUTTON, named("Delete bob")).click();
            assertThat(ada.getByRole(AriaRole.BUTTON, named("Delete bob"))).hasCount(0);
            assertNeedsSignIn(bob, "/api/messages/count");
            bob.navigate(app.address.toString());
            assertMenu(bob, "Guestbook", "Sign in");
            menuItem(bob, "Sign in").click();
            bob.locator("#sign-in-passkey").click();
            assertThat(bob.getByText("There is no account here for that passkey.")).isVisible();
        }
    }

    @ParameterizedTest
    @EnumSource
    void memberManagesPasskeysOnTwoDevices(Platform platform, @TempDir Path users) throws Exception {
        try (var app = new DemoApp(platform, users, "passkey.open-registration=true")) {
            Page work = newDevice();
            work.navigate(app.at("login").toString());
            work.locator("#sign-up-username input").fill("bob");
            work.locator("#sign-up-username input").press("Enter");
            assertMenu(work, "Guestbook", "Members", "My account", "Sign out");
            menuItem(work, "My account").click();
            assertThat(work.getByRole(AriaRole.BUTTON, named("Remove passkey"))).isDisabled();
            work.getByLabel("Passkey name").fill("Work");
            work.getByRole(AriaRole.BUTTON, named("Save")).click();
            assertThat(work.getByText("Saved", new Page.GetByTextOptions().setExact(true))).isVisible();
            work.getByRole(AriaRole.BUTTON, named("Add a passkey")).click();
            String link = takeLink(work);
            Page phone = acceptInvitation(link);
            assertMenu(phone, "Guestbook", "Members", "My account", "Sign out");
            Page other = newDevice();
            other.navigate(link);
            assertHeading(other, "Link not valid");

            // Sign in again with the second key. Its session must not be tied to the first.
            menuItem(phone, "Sign out").click();
            assertMenu(phone, "Guestbook", "Sign in");
            phone.navigate(app.at("login").toString());
            phone.locator("#sign-in-passkey").click();
            menuItem(phone, "My account").click();
            assertThat(phone.getByLabel("Passkey name")).hasCount(2);
            assertThat(phone.getByLabel("Passkey name").first()).hasValue("Work");
            assertThat(phone.getByText("Used for this session")).hasCount(1);
            phone.getByRole(AriaRole.BUTTON, named("Remove passkey")).first().click();
            assertThat(phone.getByText("Remove “Work”?")).isVisible();
            phone.getByRole(AriaRole.BUTTON, named("Remove passkey")).last().click();
            assertThat(phone.getByLabel("Passkey name")).hasCount(1);
            assertThat(phone.getByRole(AriaRole.BUTTON, named("Remove passkey"))).isDisabled();
            assertEquals(200, status(phone, "/api/messages/count"));
            assertNeedsSignIn(work, "/api/messages/count");
            work.navigate(app.at("login").toString());
            work.locator("#sign-in-passkey").click();
            assertThat(work.getByText("There is no account here for that passkey.")).isVisible();
        }
    }

    @ParameterizedTest
    @EnumSource
    void sessionsAndInvitationsBelongToOneAccount(Platform platform, @TempDir Path users) throws Exception {
        try (var app = new DemoApp(platform, users, "quarkus.webauthn.new-cookie-interval=1s")) {
            Page ada = newDevice();
            registerFirstAdministrator(ada, app);
            ada.navigate(app.at("users").toString());
            assertThat(ada.getByRole(AriaRole.BUTTON, named("Reset passkeys for ada"))).isDisabled();
            ada.getByLabel("Administrator").check();
            Page bob = acceptInvitation(inviteBob(ada));
            bob.navigate(app.at("users").toString());
            assertHeading(bob, "Users");

            // Leave the old page open while another administrator revokes the role.
            menuItem(ada, "Users").click();
            assertPasskeyCounts(ada, 2, 0);
            ada.getByRole(AriaRole.BUTTON, named("Edit bob")).click();
            ada.locator("vaadin-dialog").getByLabel("Administrator").uncheck();
            ada.getByRole(AriaRole.BUTTON, named("Save")).click();
            assertThat(ada.getByRole(AriaRole.BUTTON, named("Reset passkeys for ada"))).isDisabled();
            bob.getByRole(AriaRole.BUTTON, named("Invite link")).first().click();
            assertThat(bob.getByText("You are no longer an administrator.")).isVisible();
            assertThat(bob.locator("vaadin-dialog input[readonly]")).hasCount(0);

            // Reset the lost device and enroll a replacement.
            ada.getByRole(AriaRole.BUTTON, named("Reset passkeys for bob")).click();
            ada.getByRole(AriaRole.BUTTON, named("Reset passkeys")).click();
            String recovery = takeLink(ada);
            assertNeedsSignIn(bob, "/api/messages/count");
            Page replacement = acceptInvitation(recovery);
            assertEquals(200, status(replacement, "/api/messages/count"));
            bob.navigate(app.at("login").toString());
            bob.locator("#sign-in-passkey").click();
            assertThat(bob.getByText("There is no account here for that passkey.")).isVisible();

            // No intervening request from the old session before the name is reused.
            ada.getByRole(AriaRole.BUTTON, named("Delete bob")).click();
            assertThat(ada.getByRole(AriaRole.BUTTON, named("Delete bob"))).hasCount(0);
            Page another = acceptInvitation(inviteBob(ada));
            assertEquals(200, status(another, "/api/messages/count"));
            assertNeedsSignIn(replacement, "/api/messages/count");
            replacement.navigate(app.address.toString());
            assertMenu(replacement, "Guestbook", "Sign in");
        }
    }

    private static String inviteBob(Page admin) {
        admin.getByLabel("Username").fill("bob");
        admin.getByLabel("Username").press("Enter");
        return takeLink(admin);
    }

    private static String takeLink(Page admin) {
        String invitation = admin.locator("vaadin-dialog input[readonly]").inputValue();
        admin.getByRole(AriaRole.BUTTON, named("Close")).click();
        return invitation;
    }

    private static Page acceptInvitation(String link) {
        Page page = newDevice();
        page.navigate(link);
        page.getByRole(AriaRole.BUTTON, named("Create my passkey")).click();
        assertThat(menuItem(page, "Members")).isVisible();
        return page;
    }

    @ParameterizedTest
    @EnumSource
    void accountsSurviveARestart(Platform platform, @TempDir Path users) throws Exception {
        // The passkey belongs to localhost, whatever the port
        Page ada = newDevice();
        try (var app = new DemoApp(platform, users)) {
            registerFirstAdministrator(ada, app);
        }
        try (var app = new DemoApp(platform, users)) {
            signIn(ada, app);
        }
    }

    /** The files are the same, so an application can change its framework and keep its users. */
    @ParameterizedTest
    @EnumSource
    void accountsMoveToTheOtherPlatform(Platform from, @TempDir Path users) throws Exception {
        Page ada = newDevice();
        try (var app = new DemoApp(from, users)) {
            registerFirstAdministrator(ada, app);
        }
        Platform to = from == Platform.QUARKUS ? Platform.SPRING_BOOT : Platform.QUARKUS;
        try (var app = new DemoApp(to, users)) {
            signIn(ada, app);
        }
    }

    @ParameterizedTest
    @EnumSource
    void withOpenRegistrationAnyoneSignsUp(Platform platform, @TempDir Path users) throws Exception {
        try (var app = new DemoApp(platform, users, "passkey.open-registration=true")) {
            Page ada = newDevice();
            ada.navigate(app.at("login").toString());
            assertThat(ada.getByText("First time here?")).isHidden();
            ada.locator("#sign-up-username input").fill("ada");
            // Signs up, and does not press the sign-in button on the same page
            ada.locator("#sign-up-username input").press("Enter");
            assertMenu(ada, "Guestbook", "Members", "My account", "Sign out");

            // Neither the same name in another case, nor what Spring Security calls strangers
            assertEquals(400, status(ada, "/passkey/register-options?username=ADA"));
            assertEquals(400, status(ada, "/passkey/register-options?username=anonymousUser"));
        }
    }

    @ParameterizedTest
    @EnumSource
    void turnedOffNothingIsGuarded(Platform platform, @TempDir Path users) throws Exception {
        try (var app = new DemoApp(platform, users, "passkey.enabled=false")) {
            Page visitor = newDevice();
            visitor.navigate(app.at("moderation").toString());
            assertHeading(visitor, "Moderation");
            assertMenu(visitor, "Guestbook", "Members", "Moderation");
            assertEquals(false, visitor.evaluate(
                    "async () => (await (await fetch('/passkey/register-options?username=eve')).text()).includes('challenge')"));
        }
    }

    /** The demos have no translations of their own, so the browser tells the language. */
    @ParameterizedTest
    @EnumSource
    void thePagesAreInTheVisitorsLanguage(Platform platform, @TempDir Path users) throws Exception {
        try (var app = new DemoApp(platform, users)) {
            Page aino = newDevice("fi-FI");
            aino.navigate(app.setupLink());
            assertHeading(aino, "Kirjautumisen käyttöönotto");
            assertThat(aino).hasTitle("Kirjaudu");
            aino.locator("#first-admin-username input").fill("aino");
            aino.locator("#first-admin-create").click();
            assertMenu(aino, "Guestbook", "Members", "Käyttäjät", "Oma tili", "Kirjaudu ulos");
            menuItem(aino, "Käyttäjät").click();
            aino.getByLabel("Käyttäjätunnus").fill("ola");
            aino.keyboard().press("Enter");
            assertThat(aino.getByText("Lähetä tämä linkki käyttäjälle ola.")).isVisible();
            String invitation = aino.locator("vaadin-dialog input[readonly]").inputValue();

            Page ola = newDevice("nb-NO");
            ola.navigate(invitation);
            assertHeading(ola, "Du er invitert");
        }
        // The language of the server says nothing of the visitor; there is no Japanese
        try (var app = new DemoApp(platform, users, "user.language=fi")) {
            for (String language : new String[]{"en-GB", "ja-JP"}) {
                Page visitor = newDevice(language);
                visitor.navigate(app.at("login").toString());
                assertHeading(visitor, "Sign in");
            }
        }
        try (var app = new DemoApp(platform, users, "passkey.language=de")) {
            Page visitor = newDevice("fi-FI");
            visitor.navigate(app.at("login").toString());
            assertHeading(visitor, "Anmelden");
        }
    }

    /** On localhost the browser offers the passkeys of all applications there. */
    @ParameterizedTest
    @EnumSource
    void aPasskeyOfAnotherApplicationIsRefusedInWords(Platform platform, @TempDir Path users) throws Exception {
        Page visitor = newDevice();
        try (var other = new DemoApp(platform, users.resolve("other"))) {
            registerFirstAdministrator(visitor, other);
        }
        try (var app = new DemoApp(platform, users.resolve("this"))) {
            registerFirstAdministrator(newDevice(), app);
            visitor.navigate(app.at("login").toString());
            visitor.locator("#sign-in-passkey").click();
            assertThat(visitor.getByText("There is no account here for that passkey.")).isVisible();
            String log = app.log();
            assertTrue(log.contains("Sign-in refused: There is no account here"), log);
            assertFalse(log.contains("ERROR"), log);
        }
    }

    private static void registerFirstAdministrator(Page page, DemoApp app) throws Exception {
        page.navigate(app.setupLink());
        page.locator("#first-admin-username input").fill("ada");
        page.locator("#first-admin-create").click();
        assertMenu(page, "Guestbook", "Members", "Users", "My account", "Sign out");
    }

    private static void signIn(Page page, DemoApp app) {
        page.context().clearCookies();
        page.navigate(app.at("login").toString());
        page.locator("#sign-in-passkey").click();
        assertMenu(page, "Guestbook", "Members", "Users", "My account", "Sign out");
    }

    private static void assertHeading(Page page, String text) {
        assertThat(page.getByRole(AriaRole.HEADING, named(text).setLevel(1)).first()).isVisible();
    }

    /** The items in order, and no others; each also holds a hidden "Toggle child items". */
    private static void assertMenu(Page page, String... items) {
        assertThat(page.locator("vaadin-side-nav-item")).containsText(items);
    }

    /** How many of the listed users have one passkey, and how many have none. */
    private static void assertPasskeyCounts(Page page, int withOne, int withNone) {
        var exact = new Locator.GetByTextOptions().setExact(true);
        assertThat(page.locator("vaadin-grid").getByText("1", exact)).hasCount(withOne);
        assertThat(page.locator("vaadin-grid").getByText("0", exact)).hasCount(withNone);
    }

    private static Locator menuItem(Page page, String text) {
        return page.locator("vaadin-side-nav-item").filter(new Locator.FilterOptions().setHasText(text));
    }

    private static Page.GetByRoleOptions named(String name) {
        return new Page.GetByRoleOptions().setName(name).setExact(true);
    }


    /** Quarkus redirects to the sign-in page, which a script sees as status 0; Spring Security says 401. */
    private static void assertNeedsSignIn(Page page, String path) {
        int status = status(page, path);
        assertTrue(status == 0 || status == 401, "got " + status);
    }

    /** What a script on the page gets, with the visitor's cookies. */
    private static int status(Page page, String path) {
        return ((Number) page.evaluate("async path => (await fetch(path, {redirect: 'manual'})).status", path)).intValue();
    }

    /** A browser of its own, with an authenticator that agrees to everything. */
    private static Page newDevice() {
        return newDevice("en-US");
    }

    private static Page newDevice(String language) {
        BrowserContext context = browser.newContext(new Browser.NewContextOptions().setLocale(language));
        Page page = context.newPage();
        page.setDefaultTimeout(20_000);
        CDPSession cdp = context.newCDPSession(page);
        cdp.send("WebAuthn.enable");
        JsonObject options = new JsonObject();
        options.addProperty("protocol", "ctap2");
        options.addProperty("transport", "internal");
        options.addProperty("hasResidentKey", true);
        options.addProperty("hasUserVerification", true);
        options.addProperty("isUserVerified", true);
        options.addProperty("automaticPresenceSimulation", true);
        JsonObject params = new JsonObject();
        params.add("options", options);
        cdp.send("WebAuthn.addVirtualAuthenticator", params);
        return page;
    }
}
