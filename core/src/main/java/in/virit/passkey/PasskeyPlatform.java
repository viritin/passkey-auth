package in.virit.passkey;

/**
 * What this library needs from the framework it runs on. The framework's own
 * security does the cryptography, keeps the challenges and remembers who is signed
 * in; here it tells where to reach it and who the visitor is.
 */
public interface PasskeyPlatform {

    /** {@return the visitor identity available to the framework for this request} */
    Visitor visitor();

    /** {@return the framework endpoints used by the browser} */
    Endpoints endpoints();

    /** Authentication state reported by the framework. */
    sealed interface Visitor {
        /**
         * A visitor authenticated with a passkey.
         *
         * @param registrationId server-side {@link Credential#registrationId()} used to sign in
         */
        record SignedIn(String registrationId) implements Visitor {
        }

        /** A request known to have no signed-in user. */
        record Anonymous() implements Visitor {
        }

        /** There is no request to tell by, such as over a websocket on Quarkus. */
        record Unknown() implements Visitor {
        }
    }

    /**
     * Where the browser signs in and out.
     *
     * @param signInOptions       endpoint that issues the sign-in challenge
     * @param signInOptionsMethod HTTP method for obtaining the challenge, either {@code GET} or {@code POST}
     * @param signIn              endpoint that verifies the response and returns 404 for an unknown passkey
     * @param signOut             page that ends the session and redirects to the front page
     */
    record Endpoints(String signInOptions, String signInOptionsMethod, String signIn, String signOut) {
    }
}
