package de.marcschuler.onyxserver.service.websocket;

import de.marcschuler.onyxserver.data.Channel;
import de.marcschuler.onyxserver.data.Chat;
import de.marcschuler.onyxserver.data.User;
import de.marcschuler.onyxserver.mapper.ServerMapper;
import de.marcschuler.onyxserver.repository.ChannelRepository;
import de.marcschuler.onyxserver.repository.UserRepository;
import de.marcschuler.onyxserver.service.ServerService;
import de.marcschuler.onyxserver.webclient.WebClient;
import de.marcschuler.onyxserver.webclient.messages.server.ServerTreeChangeMessage;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class WebSocketService {

    private final WebSocketConnectionService webSocketConnectionService;
    private final ServerService serverService;

    private final ServerMapper serverMapper;
    private final UserRepository userRepository;
    private final ChannelRepository channelRepository;

    public List<WebClient> getClientsInChannel(Channel channel) {
        return getClientsInChannel(channel.getId());
    }

    public List<WebClient> getClientsInChannel(UUID id) {
        return webSocketConnectionService.clients()
                .stream().filter(client -> id.equals(client.getChannelId()))
                .toList();
    }

    public List<WebClient> getClientsInNoChannel() {
        return webSocketConnectionService.clients()
                .stream().filter(client -> client.getChannelId() == null)
                .toList();
    }

    public List<WebClient> getClientsInChat(Chat chat) {
        // every chat currently belongs to a channel
        var channel = channelRepository.findChannelByChatIs(chat)
                .orElseThrow(() -> new IllegalStateException("Chat " + chat.getId() + " has no channel"));
        return getClientsInChannel(channel.getId());
    }

    @Deprecated
    @Transactional
    public ServerTreeChangeMessage createServerTreeChangeEvent(WebClient webClient) {
        var users = userRepository.findAllById(webSocketConnectionService.userIds());
        var message = serverMapper.mapToChangeEvent(serverService.defaultServer(),
                serverMapper.mapToDTOList(users),
                serverMapper.mapToDTOList(usersOf(getClientsInNoChannel(), users)));
        message.sections().stream()
                .flatMap(s -> s.getChannels().stream())
                .forEach(c -> c.setUsers(serverMapper.mapToDTOList(usersOf(getClientsInChannel(c.getId()), users))));
        return message;
    }

    /**
     * The users of the clients, taken from already loaded users
     */
    private List<User> usersOf(List<WebClient> clients, List<User> users) {
        var ids = clients.stream().map(WebClient::getUserId).collect(Collectors.toSet());
        return users.stream().filter(user -> ids.contains(user.getId())).toList();
    }

    @Deprecated
    @Transactional
    public void updateServerTree() {
        for (var client : webSocketConnectionService.clients()) {
            try {
                client.send(createServerTreeChangeEvent(client));
            } catch (Exception e) {
                log.error("Could not send server tree update", e);
            }
        }
    }
}
