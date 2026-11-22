package de.marcschuler.onyxserver.service.websocket;

import de.marcschuler.onyxserver.data.Channel;
import de.marcschuler.onyxserver.data.Section;
import de.marcschuler.onyxserver.data.User;
import de.marcschuler.onyxserver.data.permission.Permission;
import de.marcschuler.onyxserver.dto.data.UserSimpleDTO;
import de.marcschuler.onyxserver.mapper.ServerMapper;
import de.marcschuler.onyxserver.repository.ChannelRepository;
import de.marcschuler.onyxserver.repository.UserRepository;
import de.marcschuler.onyxserver.service.PermissionService;
import de.marcschuler.onyxserver.service.ServerService;
import de.marcschuler.onyxserver.webclient.ClientVisibleServerState;
import de.marcschuler.onyxserver.webclient.WebClient;
import de.marcschuler.onyxserver.webclient.WebClientState;
import de.marcschuler.onyxserver.webclient.messages.MessageBody;
import de.marcschuler.onyxserver.webclient.messages.channel.ChannelCreateEvent;
import de.marcschuler.onyxserver.webclient.messages.channel.ChannelDeleteEvent;
import de.marcschuler.onyxserver.webclient.messages.client.ClientChannelJoinEvent;
import de.marcschuler.onyxserver.webclient.messages.client.ClientChannelLeaveEvent;
import de.marcschuler.onyxserver.webclient.messages.section.SectionCreateEvent;
import de.marcschuler.onyxserver.webclient.messages.section.SectionDeleteEvent;
import de.marcschuler.onyxserver.webclient.messages.server.ServerStateMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.ListUtils;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.*;
import java.util.function.Function;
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
    private final PermissionService permissionService;

    public List<WebClient> getClientsInChannel(Channel channel) {
        return getClientsInChannel(channel.getId());
    }

    public List<WebClient> getClientsInChannel(UUID id) {
        return webSocketConnectionService.clients()
                .stream().filter(client -> id.equals(client.getChannelId()))
                .toList();
    }

    /**
     * Updates the state of the affected clients, see {@link ServerStateChangedEvent}.
     * Runs after the commit, so the new data is visible. Without a transaction it runs right away.
     * Gets its own transaction: the one of the change is already over.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onServerStateChanged(ServerStateChangedEvent event) {
        if (event.userId() == null) {
            updateAllClientServerState();
            return;
        }
        for (var client : List.copyOf(webSocketConnectionService.clients()))
            if (client.getUserId().equals(event.userId()))
                updateSafely(client);
    }

    /**
     * Updates the state of every connected client, see {@link #updateClientServerState}
     */
    @Transactional
    public void updateAllClientServerState() {
        // a copy: clients can connect and disconnect meanwhile
        for (var client : List.copyOf(webSocketConnectionService.clients()))
            updateSafely(client);
    }

    /**
     * One client failing must not stop the others. Disconnected clients are skipped.
     */
    private void updateSafely(WebClient client) {
        if (client.getState() != WebClientState.LOGGED_IN)
            return;
        try {
            updateClientServerState(client);
        } catch (Exception e) {
            log.error("Could not update the server state of {}", client, e);
        }
    }

    /**
     * Recalculates what the client can see and sends what changed, see {@link #compareClientVisibleState}.
     * Call it after something changed that can change visibility: a section or channel was created or deleted,
     * the groups of the user or the permission overwrites changed.
     * <p>
     * The events are sent in an order the client can apply one after another:
     * <ol>
     *     <li>users leaving channels and moving between channels the client already knows</li>
     *     <li>removed channels, then removed sections</li>
     *     <li>added sections (without channels), then added channels, in the order of the server</li>
     *     <li>users joining the added channels</li>
     * </ol>
     * A client without a state gets the whole {@link ServerStateMessage} instead.
     * Runs synchronized on the client, so concurrent updates can't interleave their events.
     */
    @Transactional
    public void updateClientServerState(WebClient client) {
        synchronized (client) {
            var oldState = client.getServerState();
            var newState = calculateServerStateForClient(client);
            client.setServerState(newState);

            if (oldState == null) {
                client.send(createServerTreeChangeEvent(client));
                return;
            }

            var change = compareClientVisibleState(oldState, newState);
            if (change.isEmpty())
                return;
            log.debug("Server state of {} changed: {}", client, change);

            var addedChannels = Set.copyOf(change.channelAdded());
            var movesIntoAddedChannels = change.movedUsers().stream()
                    .filter(move -> move.to() != null && addedChannels.contains(move.to()))
                    .toList();

            // 1. users out of channels first, so no removed channel has users
            change.movedUsers().stream()
                    .filter(move -> !movesIntoAddedChannels.contains(move))
                    .forEach(move -> client.send(moveEvent(move)));

            // 2. channels before their sections: a deleted section has no channels
            change.channelRemoved().forEach(channelId -> client.send(new ChannelDeleteEvent(channelId)));
            change.sectionRemoved().forEach(sectionId -> client.send(new SectionDeleteEvent(sectionId)));

            // 3. sections before their channels. In the order of the new state, so every order is valid when it arrives
            var server = serverService.defaultServer();
            var sectionsById = server.getSections().stream()
                    .collect(Collectors.toMap(Section::getId, Function.identity()));
            var channelsById = server.getSections().stream()
                    .flatMap(section -> section.getChannels().stream())
                    .collect(Collectors.toMap(Channel::getId, Function.identity()));
            var visibleSections = List.copyOf(newState.getSections().keySet());

            for (var sectionId : change.sectionAdded()) {
                var section = sectionsById.get(sectionId);
                if (section == null)
                    continue; // deleted in the meantime
                var sectionDto = serverMapper.mapToDTOExtended(section);
                sectionDto.setChannels(List.of()); // the visible channels follow as their own events
                client.send(new SectionCreateEvent(sectionDto, visibleSections.indexOf(sectionId)));
            }

            newState.getSections().forEach((sectionId, channelIds) -> {
                for (int order = 0; order < channelIds.size(); order++) {
                    var channel = channelsById.get(channelIds.get(order));
                    if (channel == null || !addedChannels.contains(channel.getId()))
                        continue;
                    client.send(new ChannelCreateEvent(sectionId, order, serverMapper.mapToDTO(channel)));
                }
            });

            // 4. users into the channels that exist on the client now
            movesIntoAddedChannels.forEach(move -> client.send(moveEvent(move)));
        }
    }

    /**
     * The event for a user that is in another channel for the client: a join, or a leave for no (or an invisible) channel
     */
    private static MessageBody moveEvent(UserMove move) {
        return move.to() != null
                ? new ClientChannelJoinEvent(move.userId(), move.to())
                : new ClientChannelLeaveEvent(move.userId());
    }

    /**
     * The whole server as the client sees it, from its {@link WebClient#getServerState() state}: the state decides
     * which sections and channels are sent (in its order) and in which channel each user is, the server provides
     * the current data. Sections and channels deleted since the state was calculated are skipped.
     *
     * @throws IllegalStateException if the state of the client was not calculated yet, see {@link #calculateServerStateForClient}
     */
    @Transactional
    public ServerStateMessage createServerTreeChangeEvent(WebClient client) {
        var state = client.getServerState();
        if (state == null)
            throw new IllegalStateException("Server state of client " + client + " was not calculated");

        var server = serverService.defaultServer();
        var sectionsById = server.getSections().stream()
                .collect(Collectors.toMap(Section::getId, Function.identity()));
        var channelsById = server.getSections().stream()
                .flatMap(section -> section.getChannels().stream())
                .collect(Collectors.toMap(Channel::getId, Function.identity()));

        var usersInChannels = state.getUsersInChannels();
        var usersById = userRepository.findAllById(usersInChannels.keySet()).stream()
                .collect(Collectors.toMap(User::getId, serverMapper::mapToDTO));

        var sections = state.getSections().entrySet().stream()
                .filter(entry -> sectionsById.containsKey(entry.getKey()))
                .map(entry -> {
                    var sectionDto = serverMapper.mapToDTOExtended(sectionsById.get(entry.getKey()));
                    sectionDto.setChannels(entry.getValue().stream()
                            .map(channelsById::get)
                            .filter(Objects::nonNull)
                            .map(channel -> {
                                var channelDto = serverMapper.mapToDTOExtended(channel);
                                channelDto.setUsers(usersIn(usersInChannels, usersById, channel.getId()));
                                return channelDto;
                            })
                            .toList());
                    return sectionDto;
                })
                .toList();

        return new ServerStateMessage(serverMapper.mapToDTO(server), sections,
                List.copyOf(usersById.values()),
                usersIn(usersInChannels, usersById, null));
    }

    /**
     * The users the state puts into the channel
     *
     * @param channelId the channel, null for users in no (or an invisible) channel
     */
    private static List<UserSimpleDTO> usersIn(Map<String, UUID> usersInChannels, Map<String, UserSimpleDTO> usersById, @Nullable UUID channelId) {
        return usersInChannels.entrySet().stream()
                .filter(entry -> Objects.equals(entry.getValue(), channelId))
                .map(entry -> usersById.get(entry.getKey()))
                .filter(Objects::nonNull)
                .toList();
    }

    /**
     * What the client can see right now, see {@link ClientVisibleServerState}.
     * <ul>
     *     <li>a channel is visible with CHANNEL_VIEW</li>
     *     <li>a section is visible with SECTION_VIEW or if at least one of its channels is visible</li>
     *     <li>every connected user is listed. Users in a channel the client can't see are listed in no channel (null)</li>
     *     <li>a visible channel is readable with CHANNEL_CHAT_READ</li>
     * </ul>
     * Sections and channels keep the order of the server. The user and the permission overwrites are loaded once.
     * A user that doesn't exist (anymore) sees nothing.
     */
    @Transactional
    public ClientVisibleServerState calculateServerStateForClient(WebClient client) {
        var server = serverService.defaultServer();
        var user = userRepository.findById(client.getUserId()).orElse(null);
        var overwrites = permissionService.overwritesOf(server);

        // ordered, so the state can be compared and sent in the order of the server
        var sections = new LinkedHashMap<UUID, List<UUID>>();
        var visibleChannels = new HashSet<UUID>();
        var readableChannels = new HashSet<UUID>();
        if (user != null) {
            for (var section : server.getSections()) {
                var channels = section.getChannels().stream()
                        .filter(channel -> permissionService.hasAccess(user, overwrites, section, channel, Permission.CHANNEL_VIEW))
                        .toList();
                if (!channels.isEmpty() || permissionService.hasAccess(user, overwrites, section, null, Permission.SECTION_VIEW)) {
                    var channelIds = channels.stream().map(Channel::getId).toList();
                    sections.put(section.getId(), channelIds);
                    visibleChannels.addAll(channelIds);
                    // only visible channels: reading needs CHANNEL_VIEW anyway (precheck)
                    channels.stream()
                            .filter(channel -> permissionService.hasAccess(user, overwrites, section, channel, Permission.CHANNEL_CHAT_READ))
                            .forEach(channel -> readableChannels.add(channel.getId()));
                }
            }
        }

        // not Collectors.toMap: it rejects null values
        var usersInChannels = new HashMap<String, UUID>();
        for (var other : webSocketConnectionService.clients()) {
            var channelId = other.getChannelId();
            usersInChannels.put(other.getUserId(), channelId != null && visibleChannels.contains(channelId) ? channelId : null);
        }

        var state = new ClientVisibleServerState();
        state.setSections(sections);
        state.setUsersInChannels(usersInChannels);
        state.setReadableChannels(readableChannels);
        return state;
    }

    /**
     * What changed for a client between two of its states, see {@link #calculateServerStateForClient}.
     * <ul>
     *     <li>added sections and channels are in the order of the new state, removed ones in the order of the old state</li>
     *     <li>a channel that moved between two visible sections is neither added nor removed:
     *     moves are sent as their own events</li>
     *     <li>users missing in the old state count as in no channel, so a user that connected and joined a channel
     *     since then moves into it. Users missing in the new state left the server, that has its own events
     *     ({@link de.marcschuler.onyxserver.webclient.messages.client.ClientServerLeaveEvent}, kick)</li>
     * </ul>
     *
     * @param oldState the state the client has, null for none (everything in the new state is added)
     * @param newState the state the client should have
     */
    public static ClientVisibleServerStateChange compareClientVisibleState(@Nullable ClientVisibleServerState oldState,
                                                                           ClientVisibleServerState newState) {
        var oldSections = oldState != null ? oldState.getSections() : Map.<UUID, List<UUID>>of();
        var oldUsers = oldState != null ? oldState.getUsersInChannels() : Map.<String, UUID>of();
        var newSections = newState.getSections();
        var newUsers = newState.getUsersInChannels();

        var oldSectionIds = List.copyOf(oldSections.keySet());
        var newSectionIds = List.copyOf(newSections.keySet());
        var oldChannelIds = allChannels(oldSections);
        var newChannelIds = allChannels(newSections);

        // a user missing in the old state counts as in no channel: it connected since the old state was calculated
        var movedUsers = newUsers.entrySet().stream()
                .filter(user -> !Objects.equals(oldUsers.get(user.getKey()), user.getValue()))
                .map(user -> new UserMove(user.getKey(), oldUsers.get(user.getKey()), user.getValue()))
                .toList();

        return new ClientVisibleServerStateChange(
                ListUtils.subtract(newSectionIds, oldSectionIds),
                ListUtils.subtract(oldSectionIds, newSectionIds),
                ListUtils.subtract(newChannelIds, oldChannelIds),
                ListUtils.subtract(oldChannelIds, newChannelIds),
                movedUsers);
    }

    /**
     * The channels of all sections, in order
     */
    private static List<UUID> allChannels(Map<UUID, List<UUID>> sections) {
        return sections.values().stream().flatMap(List::stream).toList();
    }

    /**
     * What changed for a client, see {@link #compareClientVisibleState}
     *
     * @param sectionAdded   sections the client sees now and did not see before
     * @param sectionRemoved sections the client does not see anymore
     * @param channelAdded   channels the client sees now and did not see before
     * @param channelRemoved channels the client does not see anymore
     * @param movedUsers     users that are in another channel for the client, e.g. because they switched channels
     *                       or their channel became (in)visible
     */
    public record ClientVisibleServerStateChange(List<UUID> sectionAdded, List<UUID> sectionRemoved,
                                                 List<UUID> channelAdded, List<UUID> channelRemoved,
                                                 List<UserMove> movedUsers) {

        /**
         * @return true if nothing changed, so nothing has to be sent
         */
        public boolean isEmpty() {
            return sectionAdded.isEmpty() && sectionRemoved.isEmpty()
                    && channelAdded.isEmpty() && channelRemoved.isEmpty()
                    && movedUsers.isEmpty();
        }
    }

    /**
     * A user that is in another channel for the client
     *
     * @param userId the user id
     * @param from   the channel before, null for no (or an invisible) channel
     * @param to     the channel now, null for no (or an invisible) channel. Always different from {@code from}
     */
    public record UserMove(String userId, @Nullable UUID from, @Nullable UUID to) {

    }
}
