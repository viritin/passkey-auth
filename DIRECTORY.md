Passkey Auth adds passkey sign-in and user management to Vaadin Flow applications on Spring Boot or Quarkus.

Users sign in without a password using Face ID, a fingerprint, a device PIN
or a security key via WebAuthn.

![Guestbook sign-in page and the macOS Touch ID passkey prompt shown side by side](https://raw.githubusercontent.com/viritin/passkey-auth/main/docs/screenshots/login-touch-id.png)

Passkey Auth is designed for **single-server applications**. It stores accounts
in local JSON files, so you don't need a database, mail server or external
identity provider.

The built-in views are available in 13 languages.

- In **Users**, administrators invite people with single-use links, assign roles
  and reset passkeys if someone loses a device.
- In **My account**, users add, name and remove their own passkeys.

![The Users view showing roles, passkey counts and the invitation form](https://raw.githubusercontent.com/viritin/passkey-auth/main/docs/screenshots/users.png)

Control access to each Vaadin view with annotations such as `@AnonymousAllowed`,
`@PermitAll` and `@RolesAllowed("admin")`.

## Try it locally

Add the dependency for your framework.

- **Spring Boot** — `in.virit:passkey-auth-spring-boot:0.1.0`
- **Quarkus** — `in.virit:passkey-auth-quarkus:0.1.0`

Start the application and open the setup link from the server log to register
your first administrator.

See the [setup and production guide](https://github.com/viritin/passkey-auth#readme)
or explore the [Spring Boot](https://github.com/viritin/passkey-auth/tree/main/demo-spring-boot)
and [Quarkus](https://github.com/viritin/passkey-auth/tree/main/demo-quarkus) demos.
