package de.marcschuler.onyxserver.error.webclient;

import de.marcschuler.onyxserver.webclient.KickReason;

/**
 * The username a client wants to use is not allowed, e.g. it does not match the configured pattern or is
 * already taken by another user. The client is kicked with {@link KickReason#UNAUTHORIZED_REQUEST}.
 * The message is sent to the client and may be shown to the end user.
 */
public class InvalidUsernameException extends ClientKickException {

    public InvalidUsernameException(String message) {
        super(message, KickReason.UNAUTHORIZED_REQUEST);
    }
}
