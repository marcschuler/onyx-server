package de.marcschuler.onyxserver.webclient.handler;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.OctetKeyPair;
import de.marcschuler.onyxserver.config.WebRTConfig;
import de.marcschuler.onyxserver.data.User;
import de.marcschuler.onyxserver.dto.AuthChallengeProof;
import de.marcschuler.onyxserver.error.webclient.ClientKickException;
import de.marcschuler.onyxserver.error.webclient.ClientSecurityException;
import de.marcschuler.onyxserver.mapper.ServerMapper;
import de.marcschuler.onyxserver.service.*;
import de.marcschuler.onyxserver.service.websocket.WebSocketConnectionService;
import de.marcschuler.onyxserver.service.websocket.WebSocketService;
import de.marcschuler.onyxserver.webclient.KickReason;
import de.marcschuler.onyxserver.webclient.WebClient;
import de.marcschuler.onyxserver.webclient.WebClientState;
import de.marcschuler.onyxserver.webclient.messages.auth.AuthSuccessMessage;
import de.marcschuler.onyxserver.webclient.messages.client.ClientServerJoinEvent;
import de.marcschuler.onyxserver.webclient.messages.peer.IceServerMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;

import java.security.SignatureException;
import java.text.ParseException;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
@Slf4j
public class AuthHandler {

    private final WebSocketConnectionService webSocketConnectionService;
    private final WebSocketService webSocketService;

    private final AuthService authService;
    private final CryptoService cryptoService;
    private final UserService userService;

    private final ServerMapper serverMapper;

    private final WebRTConfig webRTConfig;
    private final ServerService serverService;
    private final PermissionService permissionService;

    @EventListener
    public void onLogin(WebSocketConnectionService.PreliminaryMessage event) throws JOSEException {

        var server = serverService.defaultServer();
        if (server.getSettings().getPassword() != null) {
            log.debug("validating server password");
            var matches = cryptoService.passwordMatches(event.body().serverPassword(), server.getSettings().getPassword());
            if (!matches)
                throw new ClientKickException("Wrong server password", KickReason.UNAUTHORIZED_REQUEST);
        }

        log.info("Responding to auth challenge");
        var content = event.body().challenge();
        var username = event.body().username();

        OctetKeyPair publicKey;
        try {
            publicKey = cryptoService.importPublicKey(event.body().publicKey());
        } catch (ParseException e) {
            throw new ClientKickException("Could not parse JWK", KickReason.INTERNAL_ERROR, e);
        }
        AuthChallengeProof proof;
        try {
            proof = cryptoService.verifyContent(content, AuthChallengeProof.class, publicKey);
        } catch (JacksonException | SignatureException | ParseException e) {
            throw new ClientKickException("Could not verify signature", KickReason.UNAUTHORIZED_REQUEST, e);
        }
        try {
            authService.validateProof(proof);
        } catch (ClientSecurityException e) {
            throw new ClientKickException(e.getMessage(), KickReason.UNAUTHORIZED_REQUEST, e);
        }

        var keyId = cryptoService.generateKeyId(publicKey);
        if (!permissionService.canLogin(keyId)) {
            log.warn("Server is in super user mode, rejecting login of {} ({})", username, keyId);
            throw new ClientKickException("Server is in super user mode", KickReason.UNAUTHORIZED_REQUEST);
        }
        if (webSocketConnectionService.clientFromKeyId(keyId).isPresent()) {
            log.info("Client {} ({}) is already connected. Kicking new instance", event.body().username(), keyId);
            throw new ClientKickException("Client is already connected", KickReason.ALREADY_CONNECTED);
        }
        var user = userService.findById(keyId)
                .orElseGet(() -> userService.registerUser(username, publicKey));
        log.info("User connected: {} ({} formerly known as {})", keyId, username, user.getUsername());
        if (user.isBanned() && permissionService.isSuperUser(user)) {
            log.warn("User {} is banned, but logs in as super user", keyId);
        } else if (user.isBanned()) {
            var reason = user.getBan().getReason();
            throw new ClientKickException(reason != null ? "You are banned from this server: " + reason : "You are banned from this server", KickReason.BANNED);
        }

        var client = webSocketConnectionService.addClient(event.connection().session(), user);
        user.setUsername(username);
        user.setLastSeen(Instant.now());
        client.setState(WebClientState.LOGGED_IN);
        client.setServerState(webSocketService.calculateServerStateForClient(client));
        userService.save(user);

        var otherClients = webSocketConnectionService.clients().stream()
                .filter(c -> !user.getId().equals(c.getUserId()))
                .toList();
        var otherUsers = userService.findAllById(otherClients.stream().map(WebClient::getUserId).toList()).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        var authSuccessEvent = new AuthSuccessMessage(null,
                authService.createJWT(user.getId()),
                serverMapper.mapToDTO(user),
                otherClients.stream()
                        .filter(c -> otherUsers.containsKey(c.getUserId()))
                        // the channel as the client sees it: null for a channel it can't see
                        .map(c -> serverMapper.mapToOnlineDTO(otherUsers.get(c.getUserId()), visibleChannelOf(client, c.getUserId())))
                        .toList()
        );
        client.send(authSuccessEvent);

        //Send ICE config
        var iceServerData = new IceServerMessage(serverMapper.mapToDTO(webRTConfig.getConfig().getIce()));
        client.send(iceServerData);

        // send join messages to all old clients
        var joinEvent = new ClientServerJoinEvent(serverMapper.mapToDTO(user));
        webSocketConnectionService.clients().stream()
                .filter(c -> c != client)
                .forEach(c -> c.send(joinEvent));

        var serverTreeChangeEvent = webSocketService.createServerTreeChangeEvent(client);
        client.send(serverTreeChangeEvent);
    }


    /**
     * The channel of the user as the client sees it, see {@link de.marcschuler.onyxserver.webclient.ClientVisibleServerState}
     *
     * @return null for no channel or one the client can't see
     */
    private static @Nullable UUID visibleChannelOf(WebClient client, String userId) {
        return client.getServerState().getUsersInChannels().get(userId);
    }
}
