package de.marcschuler.onyxserver.service;

import de.marcschuler.onyxserver.data.Channel;
import de.marcschuler.onyxserver.data.User;
import de.marcschuler.onyxserver.data.permission.Permission;
import de.marcschuler.onyxserver.repository.ChannelRepository;
import de.marcschuler.onyxserver.repository.UserRepository;
import de.marcschuler.onyxserver.service.gameintegration.SteamGameIntegration;
import de.marcschuler.onyxserver.service.websocket.WebSocketConnectionService;
import de.marcschuler.onyxserver.webclient.WebClient;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class GameIntegrationService {

    private final Optional<SteamGameIntegration> steamGameIntegration;
    private final WebSocketConnectionService webSocketConnectionService;
    private final PermissionService permissionService;
    private final ServerService serverService;
    private final UserRepository userRepository;
    private final ChannelRepository channelRepository;
    private final TransactionTemplate transactionTemplate;

    @PostConstruct
    void init(){
        if (this.steamGameIntegration.isPresent()){
            log.info("using steam game integration");
        }else {
            log.info("no steam game integration provided");
        }
    }

    @Scheduled(cron = "${onyx.game-integration.steam.scheduler:-}")
    public void updateSteamClients() {
        steamGameIntegration.ifPresent(integration -> {
            var clients = webSocketConnectionService.clients();
            if (clients.isEmpty()) {
                return;
            }
            // only permitted clients are looked up, the others lose their game
            var permitted = permittedClients(clients, Permission.SELF_GAMEINTEGRATION_STEAM);
            clients.stream()
                    .filter(client -> !permitted.contains(client))
                    .forEach(client -> client.setGame(null));
            if (permitted.isEmpty()) {
                return;
            }
            log.debug("Updating steam game integration for {} of {} clients", permitted.size(), clients.size());
            integration.updateClients(permitted);
        });
    }

    /**
     * The clients whose user has the permission, checked in the channel the client is in (or server-wide if in none).
     * Users and overwrites are loaded once. The transaction only covers the checks, not the requests to the game API.
     */
    private List<WebClient> permittedClients(List<WebClient> clients, Permission permission) {
        return Objects.requireNonNull(transactionTemplate.execute(status -> {
            var overwrites = permissionService.overwritesOf(serverService.defaultServer());
            var users = userRepository.findAllById(clients.stream().map(WebClient::getUserId).distinct().toList()).stream()
                    .collect(Collectors.toMap(User::getId, Function.identity()));
            var channels = channelRepository.findAllById(clients.stream().map(WebClient::getChannelId).filter(Objects::nonNull).distinct().toList()).stream()
                    .collect(Collectors.toMap(Channel::getId, Function.identity()));

            return clients.stream()
                    .filter(client -> {
                        var user = users.get(client.getUserId());
                        if (user == null)
                            return false;
                        var channel = client.getChannelId() != null ? channels.get(client.getChannelId()) : null;
                        var section = channel != null ? channel.getSection() : null;
                        return permissionService.hasAccess(user, overwrites, section, channel, permission);
                    })
                    .toList();
        }));
    }
}
