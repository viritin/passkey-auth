# Passkey Auth

Sign-in with **passkeys instead of passwords** for Vaadin applications, on **Quarkus**
or **Spring Boot**. Add one dependency to get:

- sign-in with Face ID, a fingerprint, a PIN or a security key
- a one-time screen where the first administrator registers, with a code from the server's log
- a **Users** view: invite people with a single-use link, give them roles, remove them
- a **My account** view to add, name and remove your own passkeys
- access rules for views with the standard annotations
- all of it in 13 languages

There are no passwords to store, leak or reset, and no mail server, database or
outside identity service to run. Users are kept as **plain JSON files**. It is meant for
applications that run on **one server**; with several, use a real identity provider.

> A young library: names may still change before 1.0.

## Quick start

**Spring Boot**

```xml
<dependency>
    <groupId>in.virit</groupId>
    <artifactId>passkey-auth-spring-boot</artifactId>
    <version>0.1.0</version>
</dependency>
```

**Quarkus**

```xml
<dependency>
    <groupId>in.virit</groupId>
    <artifactId>passkey-auth-quarkus</artifactId>
    <version>0.1.0</version>
</dependency>
```

Start the application and open the link in its log:

```
There is no administrator yet. To register the first one, open
    http://localhost:8080/login#setup=7KQM-XW3T-9HRB
or enter the setup code 7KQM-XW3T-9HRB on the sign-in page.
```

You are now the administrator, and invite the others from **Users**. The code shows
that you have access to the server, so nobody else can claim a new application first.
The code expires after 24 hours or as soon as the first passkey is registered.
If it expires before setup, open the sign-in page again to have the server log
a fresh random code. Protect the server log as you would the setup link.

Then say who may open each view:

| Annotation | Who |
| --- | --- |
| `@AnonymousAllowed` | Anyone |
| `@PermitAll` | Anyone signed in |
| `@RolesAllowed("moderator")` | People with one of the roles |
| `@DenyAll` | Nobody |
| none | Per `passkey.default-access`: signed-in people, or anyone |

A visitor who needs to sign in is sent to the sign-in page and back to the view
afterwards. Someone signed in without the role sees the ordinary "not found" page.

**Put the access annotation on each view.** Passkey Auth checks the navigation
target only. An annotation on a parent layout (`@Layout`, `@ParentLayout` or
`@Route(layout = …)`) does not protect its child views. For example, put
`@RolesAllowed("admin")` on every admin view even if the layout has it too.

Two small complete applications to copy from:
[demo-spring-boot](demo-spring-boot) and [demo-quarkus](demo-quarkus).

```sh
./mvnw install -DskipTests -DskipITs
java -jar demo-spring-boot/target/passkey-auth-demo-spring-boot.jar
java -jar demo-quarkus/target/quarkus-app/quarkus-run.jar
```

Or in development mode, in the demo's folder, `../mvnw spring-boot:run` or
`../mvnw quarkus:dev`.

## Taking it to production

1. **Use HTTPS.** Browsers offer passkeys only over HTTPS, or on `localhost`. A plain
   `http://` address on the local network does not work.
2. **Set the public address.** Passkeys belong to its host name, so choose one to keep:
   changing it later makes every registered passkey useless.
   ```properties
   passkey.origin=https://app.example.org
   ```
3. **Choose where users are kept.** The default is a folder in the working directory.
   If the application starts in another place, it finds no users and asks for a first
   administrator again.
   ```properties
   passkey.users-dir=/var/lib/myapp/users
   ```
4. **Restarts.** On Quarkus, set `QUARKUS_HTTP_AUTH_SESSION_ENCRYPTION_KEY` (at least 16
   random characters) in the environment, or a restart signs everybody out. On Spring
   Boot sign-ins live in the HTTP session, so there a restart signs people out unless
   the application stores its sessions.

## Configuration

The same on both platforms:

| Key | Default | Meaning |
| --- | --- | --- |
| `passkey.origin` | `localhost` | The public address of the application. |
| `passkey.users-dir` | `passkey-users` | Where users, passkeys and invitations are stored. |
| `passkey.app-name` | – | The application's name: on the sign-in pages, in invitations, and in the browser when it creates a passkey. |
| `passkey.app-icon` | – | The icon on the sign-in pages: an address such as `/images/logo.svg`, or one of Vaadin's icons, such as `vaadin:book`. |
| `passkey.language` | – | Fixes the language of the library's texts, such as `fi`. See [Languages](#languages). |
| `passkey.roles` | – | The application's own roles, comma separated, offered in **Users**. |
| `passkey.default-access` | `signed-in` | Who may open a view without an access annotation: `signed-in` or `public`. |
| `passkey.setup-code` | new at each start | Optional fixed code for the first 24 hours after each start. Use a long secret and remove the setting after setup. |
| `passkey.enabled` | `true` | Off: nothing is guarded, and the application works in full for everyone. |
| `passkey.open-registration` | `false` | On: anyone may create an account, always as an ordinary `user`. For public demos. |
| `passkey.max-users` | `500` | Cap on accounts created through open registration. |
| `passkey.account-retention` | – | Removes accounts this long after their first passkey, such as `7d`. |

On Quarkus these set up the WebAuthn extension too; its own `quarkus.webauthn.*` keys
win where given.

## The sign-in pages

Set `passkey.app-name` and `passkey.app-icon` to show the application's name and icon
at the top of the sign-in and invitation cards. On Spring Boot the icon is let through without
signing in.

For anything else there, make a bean:

```java
@Component // on Quarkus @ApplicationScoped
class Welcome implements SignInHeader {
    @Override
    public com.vaadin.flow.component.Component create() {
        return new VerticalLayout(new Image("/images/logo.svg", "Acme"), new Span("For the staff of Acme"));
    }
}
```

It is shown in place of the name and icon. The pages are open to everyone; on Spring
Boot, files it uses other than `passkey.app-icon` need a rule of their own.

## Languages

English, Danish, Dutch, Finnish, French, German, Icelandic, Italian, Norwegian (Bokmål),
Polish, Portuguese, Spanish and Swedish.

The library speaks the application's language when it has one: when it has translations
(an `I18NProvider`), or has set the locale of the UI or session itself. Otherwise it goes
by the browser. English is used when there is nothing better. To decide yourself, set
`passkey.language` to a language, or to `ui` for always using the locale of the UI. That
is needed when an application without an `I18NProvider` lets people pick a language, as
picking the server's own cannot be told from not picking.

**To change a text or add a language,** put `passkey-auth.properties` (English) or
`passkey-auth_xx.properties` in the application's resources, in UTF-8, with only the
lines that differ. The keys are in
[messages.properties](core/src/main/resources/in/virit/passkey/messages.properties).

**In the menu,** the titles of the library's views come from `@Menu`, in English. Ask for
them in the visitor's language with
`access.menuText(entry.menuClass(), entry.title())`, or with Viritin's `MainLayout`:

```java
@Override protected String getMenuText(Class<?> view, String defaultText) {
    return access.menuText(view, defaultText);
}
```

## In the application

**The menu** is the application's own. Ask `ViewAccess` what belongs in it:

```java
MenuConfiguration.getMenuEntries().stream()
        .filter(entry -> access.inMenu(entry.menuClass()))
```

**The layout.** Annotate it with `@Layout` and the library's **Users** and **My account**
appear inside it. The sign-in pages stand outside, so put `@StyleSheet` annotations on
the `AppShellConfigurator`, not on the layout.

**Parts of a view.** `access.signedIn()` and `access.hasRole("moderator")` tell whether to
offer an action. Ask again where the action is carried out. `CurrentUser.get()` tells
who is there.

**Files and endpoints need their own check.** An annotation guards the view, not the
endpoint its images come from. Send them with `Cache-Control: private`, never `public`.

- *Spring Boot:* everything that is not a view or Vaadin's own resource needs a sign-in
  by default. For other rules, define the filter chain yourself:
  ```java
  @Bean
  SecurityFilterChain chain(HttpSecurity http, PasskeySecurity passkeys) throws Exception {
      return http
              .authorizeHttpRequests(requests -> requests.requestMatchers("/api/public/**").permitAll())
              .with(passkeys, Customizer.withDefaults())
              .build();
  }
  ```
  To enforce `@PreAuthorize("hasRole('moderator')")` on controllers or services,
  add `@EnableMethodSecurity` to your Spring application or configuration class,
  as in the [Spring Boot demo](demo-spring-boot/src/main/java/demo/Application.java).
  Spring Boot leaves method security off by default. Without it, that annotation
  has no effect and the HTTP rules alone apply.
- *Quarkus:* endpoints are open unless annotated, as always. `@Authenticated` and
  `@RolesAllowed` see the same roles. In code, use
  `access.hasRole(identity.getPrincipal(), "moderator")`.

**Removed users.** `UserStore.UserDeleted` is published as a CDI or Spring event, for
removing what the application keeps about them.

**Quarkus: `@RolesAllowed` views that update from a background thread.** Quarkus checks
the annotation also on each non-private method of the view class, against the current
HTTP request. A call from another thread, such as through `ui.access`, has no request
and fails with `ContextNotActiveException`. Keep such code in `private` methods or in an
inner component class.

## Roles

Everyone with an account has the role `user`, and an `admin` may open **Users**. Add
the application's own with `passkey.roles`. A change applies on that person's next
navigation or request, without signing in again; so does removing them. The only
administrator with a passkey can neither give up the role nor be removed.

With open registration nobody becomes an administrator by signing up. To have one,
register them with open registration off, then turn it on.

## Invitations and lost devices

**Add another device.** While signed in, open **My account** and choose
**Add a passkey**. Open the private link on your other device and create
a passkey there. This signs you in on that device with the same account and
roles. Creating the link uses your active session without asking for the
passkey again. Anyone with the link can enroll a passkey, so keep it private.

**Remove a passkey.** Give your passkeys names such as *Work* and *Phone*.
The list marks the one used for the current session. Before leaving a job,
sign in with *Phone* and remove *Work*. This signs out sessions using *Work*
and cancels pending links. Other passkeys keep working. You must keep at
least one passkey. A synced passkey may be available on several devices.
Removing it here revokes all copies for this application.

**Invite link** lets someone add a passkey. Existing passkeys keep working.
Each new link, including one created in **My account**, replaces the previous
one for that account. It works once and expires after 24 hours. Verify the
recipient's identity before sharing a link.

Copy the whole link, including the part after `#`. The browser omits that part
from the initial HTTP request. The registration requests carry the secret in
the `Passkey-Invite` or `Passkey-Setup-Code` header. Keep those headers out of
request logs. The account file stores only a hash of the invitation token.

**Lost device.** In **Users**, choose **Reset passkeys** on the user's row and
confirm. This revokes all their passkeys, sessions and previous invitations,
keeps their profile and roles, and gives you a new registration link. If you
close the dialog too soon, use **Invite link** to issue another one.

**Only administrator.** Keep a second administrator enrolled if possible.
The last administrator with a passkey cannot be reset from the UI. To recover
that account with server access, take the application offline, back up
`passkey.users-dir` and restrict access to the recovery operator. Start with
an empty temporary `passkey.users-dir`, the same public origin and open
registration off. Register the administrator under the same username using the
setup code, then stop the application. Replace only that administrator's
`users/<username>.json` in the original directory with the newly created file.
Restore the original configuration before restarting. Reapply any extra roles
and display name. Other accounts keep their passkeys.

## Account files and upgrades

Each account and its latest invitation share one JSON file. The file system
must support atomic replacement in the same directory. If an account file
cannot be read, fix it or restore a backup before starting the application.

Before upgrading an older installation, back up the directory. On first start,
the library adds random IDs to existing accounts and passkey registrations.
Users keep their passkeys and sign in again. Old links in the separate
`invites` directory are ignored. Issue fresh links for outstanding invitations.

## How it is built

| Module | What |
| --- | --- |
| `core` | Views, users, invitations and access rules. Knows neither framework. |
| `quarkus` | On top of the first-party `quarkus-security-webauthn` extension. |
| `spring-boot` | On top of Spring Security's WebAuthn support, as an auto-configuration. |
| `demo-quarkus`, `demo-spring-boot` | The same small guestbook on each. |
| `integration-tests` | Browser tests for both demos, including multi-device sign-in and recovery. |

The frameworks do the cryptography, the challenges and the sessions; the library adds
who may register, and everything people see. A port to another framework implements
`PasskeyPlatform` and the two registration endpoints that ask `Registration`.

The files are the same on both, so an application can change its framework and keep its
users. The exception is passkeys registered before version 0.1, which work on Quarkus only.

```sh
./mvnw verify
```

The browser tests are part of it. JDK 21 or newer is enough.

### Releasing

```sh
./mvnw release:prepare release:perform
```

`prepare` runs all the tests, the demos included, and tags the version. `perform`
publishes the libraries to Maven Central with the `release` profile, which leaves the
demos and the integration tests out. It needs a GPG key, and the Central Portal's token
as the server `central` in `~/.m2/settings.xml`.

## License

[Apache License 2.0](LICENSE)
