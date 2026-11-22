package de.marcschuler.onyxserver.webclient;

import com.fasterxml.jackson.annotation.JsonIgnore;
import de.marcschuler.onyxserver.Util;
import de.marcschuler.onyxserver.data.Channel;
import de.marcschuler.onyxserver.error.webclient.PermissionDeniedException;
import de.marcschuler.onyxserver.service.gameintegration.Game;
import de.marcschuler.onyxserver.service.websocket.ServerStateChangedEvent;
import de.marcschuler.onyxserver.service.websocket.WebSocketConnectionService;
import de.marcschuler.onyxserver.webclient.messages.MessageBody;
import de.marcschuler.onyxserver.webclient.messages.connection.ClientKickEvent;
import de.marcschuler.onyxserver.webclient.messages.connection.KickedEvent;
import de.marcschuler.onyxserver.webclient.messages.gameintegration.GameIntegrationUpdate;
import jakarta.annotation.Nullable;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.time.Instant;
import java.util.UUID;

/**
 * A connected and authenticated client. Holds only ids, never entities: entities would be loaded once
 * and go stale (groups, bans, a moved or deleted channel). Load them when needed, e.g. for permission checks.
 */
@RequiredArgsConstructor
@Getter
@Slf4j
public class WebClient {
    @JsonIgnore
    private final WebSocketConnectionService webSocketConnectionService;
    @JsonIgnore
    private final WebSocketSession session;
    private final Instant joined = Instant.now();
    private final String userId;

    @NotNull
    @Setter
    private WebClientState state;

    @Getter
    @Setter
    private ClientVisibleServerState serverState;

    /**
     * The voice channel the client is in, changed with {@link #joinChannel} and {@link #leaveChannel}
     */
    @Nullable
    private volatile UUID channelId;

    @NotNull
    private final WebClientGameIntegration integration = new WebClientGameIntegration();

    public void setGame(@Nullable Game game) {
        var currentGame = getIntegration().getGame();
        if (currentGame == game)
            return;
        log.info("Updating game for {} to: {}", userId, game);
        getIntegration().setGame(game);
        webSocketConnectionService.sendToAll(new GameIntegrationUpdate(userId, game));
    }

    /**
     * Takes the entity, so a caller has to load the channel first and can't join one that doesn't exist.
     * Only its id is kept. Only clients that can see the channel are told, see {@link ServerStateChangedEvent}
     */
    public void joinChannel(@NonNull Channel channel) throws PermissionDeniedException {
        var newChannelId = channel.getId();
        if (newChannelId.equals(channelId)) {
            log.info("Client wanted to join already used channel {}", newChannelId);
            return;
        }
        this.channelId = newChannelId;
        webSocketConnectionService.serverStateChanged(null);
    }

    /**
     * Only clients that could see the channel are told, see {@link ServerStateChangedEvent}
     */
    public void leaveChannel() {
        if (channelId == null) {
            log.warn("Client {} already is in no channel", this);
            return;
        }
        this.channelId = null;
        webSocketConnectionService.serverStateChanged(null);
    }

    /**
     * Kicks this client
     *
     * @param reason the reason. May be null
     * @param message an admin-defined message related to the kick. May be null
     */
    public void kick(@Nullable KickReason reason, @Nullable String message) {
        this.state = WebClientState.INVALID;
        if (reason == null)
            reason = KickReason.OTHER;
        log.info("Kicking client {} for reason: {}", this, reason);
        send(new KickedEvent(reason, message));
        webSocketConnectionService.remove(this);
        webSocketConnectionService.sendToAll(new ClientKickEvent(userId, reason, message));
        try {
            getSession().close(); //TODO check if we can ignore the IOException
        } catch (IOException e) {
            log.error("Could not close session", e);
        }
    }

    public void send(MessageBody messageBody) {
        var data = Util.objectMapper.writeValueAsBytes(messageBody);
        log.debug("Sending to client {}: {}", this, new String(data));
        try {
            synchronized (getSession()) {
                this.session.sendMessage(new TextMessage(data));
            }
        } catch (IOException e) {
            log.error("Could not send message to client: {}", this, e);
            if (getState() != WebClientState.INVALID) {
                kick(KickReason.INTERNAL_ERROR, null);
            }
        }
    }

    @Override
    public String toString() {
        return "WebClient{" +
                "userId=" + userId +
                ", channelId=" + channelId +
                ", state=" + state +
                '}';
    }
}
