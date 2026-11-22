package de.marcschuler.onyxserver.service.websocket;

import de.marcschuler.onyxserver.Util;
import de.marcschuler.onyxserver.data.User;
import de.marcschuler.onyxserver.error.webclient.ClientKickException;
import de.marcschuler.onyxserver.error.webclient.NoClientException;
import de.marcschuler.onyxserver.error.webclient.PermissionDeniedException;
import de.marcschuler.onyxserver.service.AuthService;
import de.marcschuler.onyxserver.webclient.*;
import de.marcschuler.onyxserver.webclient.messages.MessageBody;
import de.marcschuler.onyxserver.webclient.messages.auth.AuthChallengeRequest;
import de.marcschuler.onyxserver.webclient.messages.auth.AuthChallengeResponse;
import de.marcschuler.onyxserver.webclient.messages.client.ClientServerLeaveEvent;
import de.marcschuler.onyxserver.webclient.messages.connection.KickedEvent;
import de.marcschuler.onyxserver.webclient.messages.error.NoPermissionMessage;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.Vector;
import java.util.function.Function;
import java.util.function.Predicate;

@Service
@Slf4j
@RequiredArgsConstructor
public class WebSocketConnectionService extends TextWebSocketHandler {

    private final ApplicationEventPublisher applicationEventPublisher;
    private final AuthService authService;

    private final ObjectMapper objectMapper;

    @Value("${onyx.auth.expire-login}")
    private Duration expireLogin;

    private final List<PreliminaryConnection> preliminaryConnections = new Vector<>();
    private final List<WebClient> clients = new Vector<>();


    @Override
    public synchronized void afterConnectionEstablished(WebSocketSession session) throws IOException {
        log.info("Added websocket {} from {}", session.getId(), session.getRemoteAddress());
        var connection = new PreliminaryConnection(LocalDateTime.now(), session);
        connection.send(new AuthChallengeRequest(authService.createChallenge()));
        this.preliminaryConnections.add(connection);
    }

    @Scheduled(fixedRate = 15_000)
    public synchronized void cleanPreliminaryConnections() {
        var cutoff = LocalDateTime.now().minus(expireLogin);
        preliminaryConnections.stream()
                .filter(connection -> connection.created().isBefore(cutoff))
                .toList()
                .forEach(connection -> {
                    preliminaryConnections.remove(connection);
                    try {
                        connection.session().close();
                    } catch (IOException e) {
                        log.error("Could not close preliminary session {}", connection.session().getId(), e);
                    }
                });
    }

    @EventListener(ContextClosedEvent.class)
    public synchronized void onShutdown(){
        log.info("Shutting down, kicking all clients");

        clients().stream().forEach(client -> {
            client.kick(KickReason.SERVER_SHUTDOWN,null);
        });
    }

    /**
     * adds a new client and removes if from preliminary list
     *
     * @param session the session
     * @param user    the associated user
     * @return
     */
    public WebClient addClient(WebSocketSession session, User user){
        log.info("Added new client {}", user.getUsername());
        this.preliminaryConnections.removeIf(c -> c.session==session);
        var client = new WebClient(this, session, user.getId());
        this.clients.add(client);
        return client;
    }

    @Override
    public synchronized void handleTextMessage(WebSocketSession session, TextMessage message) {
        log.debug("Received message {} from {}", new String(message.asBytes()), session);
        var event = objectMapper.readValue(message.asBytes(), MessageBody.class);

        if (event.getClass().equals(AuthChallengeResponse.class)) {
            var connection = preliminaryConnections.stream()
                    .filter(c -> c.session == session)
                    .findFirst().orElseThrow();
            try {
                applicationEventPublisher.publishEvent(new PreliminaryMessage((AuthChallengeResponse) event, connection));
            } catch (ClientKickException e) {
                log.info("Kicking preliminary connection. Reason: {}", e.getMessage());
                preliminaryConnections.remove(connection);
                try {
                    connection.send(new KickedEvent(e.getReason(), e.getMessage()));
                    connection.session().close();
                } catch (IOException ex) {
                    log.error("Could not kick preliminary connection {}", session.getId(), ex);
                }
            }
            return;
        }

        var client = clientFromSession(session).orElseThrow(() -> new NoClientException("Client for session " + session.getId() + " not found"));
        if (!client.getState().isInteractionAllowed()) {
            log.warn("Client tried to use event without being allowed to {}", event.getClass());
            client.kick(KickReason.UNAUTHORIZED_REQUEST, null);
        }

        log.debug("Sending event {} to bus", event.getClass().getSimpleName());
        try {
            applicationEventPublisher.publishEvent(new ClientMessage<>(event, client, LocalDateTime.now()));
        } catch (PermissionDeniedException e) {
            log.info("User did not have permission to {}: {}", e.getMessage(), e.getMessage());
            log.debug("Exception was", e);
            client.send(new NoPermissionMessage(e.getPermission(), null));
        } catch (ClientKickException e) {
            log.info("Kicking client. Reason: {}", e.getMessage());
            log.debug("Exception was", e);
            client.kick(e.getReason(), null);
        } catch (Exception e) {
            log.error("Uncaught exception while handling a message from client '{}'", client, e);
            throw new RuntimeException(e);
        }
    }

    public void remove(WebClient client) {
        clients.remove(client);
    }

    public void sendToAll(MessageBody messageBody) {
        clients.parallelStream()
                .forEach(client -> client.send(messageBody));
    }

    /**
     * The logged in clients that see the channel, see {@link ClientVisibleServerState}
     */
    public List<WebClient> clientsSeeingChannel(UUID channelId) {
        return List.copyOf(clients).stream()
                .filter(client -> client.getState() == WebClientState.LOGGED_IN)
                .filter(client -> client.getServerState() != null && client.getServerState().seesChannel(channelId))
                .toList();
    }

    /**
     * Sends to every client that sees the channel, see {@link ClientVisibleServerState}
     *
     * @param event built per client, e.g. for its own order of the channel
     */
    public void sendToClientsSeeingChannel(UUID channelId, Function<WebClient, MessageBody> event) {
        sendToClients(state -> state.seesChannel(channelId), event);
    }

    /**
     * Sends to every client that sees the section, see {@link ClientVisibleServerState}
     *
     * @param event built per client, e.g. for its own order of the section
     */
    public void sendToClientsSeeingSection(UUID sectionId, Function<WebClient, MessageBody> event) {
        sendToClients(state -> state.seesSection(sectionId), event);
    }

    /**
     * Sends to every client that can read the chat of the channel (CHANNEL_CHAT_READ), see {@link ClientVisibleServerState}
     */
    public void sendToClientsReading(UUID channelId, MessageBody event) {
        sendToClients(state -> state.readsChannel(channelId), client -> event);
    }

    /**
     * Sends to every logged in client whose state matches. Uses the stored states, so there is no permission check:
     * they are up to date as long as every change of visibility publishes a {@link ServerStateChangedEvent}
     */
    private void sendToClients(Predicate<ClientVisibleServerState> matches, Function<WebClient, MessageBody> event) {
        for (var client : List.copyOf(clients)) {
            var state = client.getServerState();
            if (client.getState() == WebClientState.LOGGED_IN && state != null && matches.test(state))
                client.send(event.apply(client));
        }
    }

    @Override
    public synchronized void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        log.info("Session for ws:{} closed because {}", session.getId(), status);
        clientFromSession(session)
                .ifPresent(client -> {
                    // invalid first: the session is closed, nothing must be sent to it anymore
                    client.setState(WebClientState.INVALID);
                    // still listed while leaving, so the other clients see the user leave the channel
                    if (client.getChannelId() != null)
                        client.leaveChannel();
                    clients.remove(client);
                    sendToAll(new ClientServerLeaveEvent(client.getUserId()));
                });
    }

    /**
     * Publishes that something changed that can change what clients see, see {@link ServerStateChangedEvent}
     *
     * @param userId only the clients of this user are affected, null for all clients
     */
    public void serverStateChanged(@Nullable String userId) {
        applicationEventPublisher.publishEvent(new ServerStateChangedEvent(userId));
    }


    public Optional<WebClient> clientFromSessionId(@NonNull String id) {
        return this.clients.stream()
                .filter(s -> s.getSession().getId().equals(id))
                .findFirst();
    }

    public Optional<WebClient> clientFromKeyId(@NotNull String id) {
        return this.clients.stream()
                .filter(s -> s.getUserId().equals(id))
                .findFirst();
    }

    public Optional<WebClient> clientFromSession(@NonNull WebSocketSession session) {
        return this.clients.stream()
                .filter(s -> s.getSession() == session)
                .findFirst();
    }

    public List<WebClient> clients() {
        return this.clients;
    }

    /**
     * @return the ids of all connected users. Load the users when needed, see {@link WebClient}
     */
    public List<String> userIds() {
        return clients().stream()
                .map(WebClient::getUserId)
                .toList();
    }

    public record PreliminaryConnection(LocalDateTime created, WebSocketSession session) {

        void send(MessageBody message) throws IOException {
            this.session.sendMessage(new TextMessage(Util.objectMapper.writeValueAsBytes(message)));
        }
    }

    public record PreliminaryMessage(AuthChallengeResponse body, PreliminaryConnection connection) {

    }
}
