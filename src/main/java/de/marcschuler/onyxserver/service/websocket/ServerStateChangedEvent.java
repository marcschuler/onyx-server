package de.marcschuler.onyxserver.service.websocket;

import org.jspecify.annotations.Nullable;

/**
 * Something changed that can change what clients see, e.g. a channel was created or a user joined a channel.
 * The state of the affected clients is recalculated and the difference is sent to them, see
 * {@link WebSocketService#updateClientServerState}. Published within a transaction, it is handled after the commit.
 *
 * @param userId only the clients of this user are affected, null for all clients
 */
public record ServerStateChangedEvent(@Nullable String userId) {

    /**
     * All clients are affected
     */
    public static ServerStateChangedEvent all() {
        return new ServerStateChangedEvent(null);
    }

    /**
     * Only the clients of the user are affected, e.g. the groups of the user changed
     */
    public static ServerStateChangedEvent user(String userId) {
        return new ServerStateChangedEvent(userId);
    }
}
