package dev.hwei.google;

import dev.hwei.common.ServiceUnavailableException;

/** Google n'est pas configuré, pas connecté, ou l'utilisateur a révoqué l'accès. */
public class GoogleNotConnectedException extends ServiceUnavailableException {

    public GoogleNotConnectedException(String message) {
        super(message);
    }
}
