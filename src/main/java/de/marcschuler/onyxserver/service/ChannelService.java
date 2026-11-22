package de.marcschuler.onyxserver.service;

import de.marcschuler.onyxserver.Util;
import de.marcschuler.onyxserver.data.Channel;
import de.marcschuler.onyxserver.data.Chat;
import de.marcschuler.onyxserver.data.Section;
import de.marcschuler.onyxserver.dto.data.ChannelDTO;
import de.marcschuler.onyxserver.mapper.ServerMapper;
import de.marcschuler.onyxserver.repository.ChannelRepository;
import de.marcschuler.onyxserver.repository.SectionRepository;
import de.marcschuler.onyxserver.service.websocket.WebSocketConnectionService;
import de.marcschuler.onyxserver.service.websocket.WebSocketService;
import de.marcschuler.onyxserver.webclient.messages.channel.ChannelChangeEvent;
import de.marcschuler.onyxserver.webclient.messages.channel.ChannelMoveEvent;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class ChannelService {

    private final WebSocketService webSocketService;
    private final WebSocketConnectionService webSocketConnectionService;

    private final SectionRepository sectionRepository;
    private final ChannelRepository channelRepository;

    private final ServerMapper serverMapper;
    private final PermissionOverwriteService permissionOverwriteService;

    @PersistenceContext
    private EntityManager entityManager;

    public Channel create(String name, Section section) {
        var channel = new Channel();
        channel.setName(name);
        channel.setChat(new Chat());
        section.getChannels().add(channel);
        // saved through the section: the section writes section_id and the order of the channel
        var saved = sectionRepository.save(section);
        channel = saved.getChannels().getLast();
        // the clients that can see the channel get a ChannelCreateEvent
        webSocketConnectionService.serverStateChanged(null);
        log.info("Creating channel {} ({})", channel.getName(), channel.getId());
        return channel;
    }

    public Optional<Channel> get(UUID channelId) {
        return channelRepository.findById(channelId);
    }

    public void order(Channel channel, int newOrder) {
        log.info("Reordering channel {} to order {}", channel.getName(), newOrder);
        var section = channel.getSection();
        Util.reorder(section.getChannels(), channel, newOrder);
        sectionRepository.save(section);

        // directly, not as event: the states must have the new order before the move is sent.
        // The diff sends nothing, reordering changes no visibility
        webSocketService.updateAllClientServerState();
        // the order among the channels the client sees, not of the server
        webSocketConnectionService.sendToClientsSeeingChannel(channel.getId(), client ->
                new ChannelMoveEvent(channel.getId(), client.getServerState().channelOrder(channel.getId()), null));
    }

    public void move(Channel channel, Section newSection, int newOrder) {
        if (channel.getSection().getId().equals(newSection.getId())) {
            log.warn("Tried to move channel {} ({}) to the same section {} ({})", channel.getName(), channel.getId(), newSection.getName(), newSection.getId());
            return;
        }
        log.info("Moving channel {} to section {} and order {}", channel.getName(), newSection.getName(), newOrder);
        var oldSection = channel.getSection();

        oldSection.getChannels().remove(channel);
        newSection.getChannels().add(newOrder, channel);
        sectionRepository.saveAll(List.of(oldSection, newSection));

        // the section decides about visibility too: clients that can't see the channel anymore get a delete, new ones
        // a create (at the right place). Only the clients that saw it before and after get a move.
        // Directly, not as event: the states must be updated before the move is sent
        var sawBefore = webSocketConnectionService.clientsSeeingChannel(channel.getId());
        webSocketService.updateAllClientServerState();
        sawBefore.stream()
                .filter(client -> client.getServerState().seesChannel(channel.getId()))
                .forEach(client -> client.send(new ChannelMoveEvent(channel.getId(),
                        client.getServerState().channelOrder(channel.getId()), newSection.getId())));
    }

    public void delete(Channel channel) {
        var section = channel.getSection();

        webSocketService.getClientsInChannel(channel)
                .forEach(client -> client.leaveChannel());

        permissionOverwriteService.deleteAllOf(channel);
        section.getChannels().removeIf(c -> c.equals(channel));
        sectionRepository.save(section);
        channelRepository.delete(channel);

        // the clients that could see the channel get a ChannelDeleteEvent
        webSocketConnectionService.serverStateChanged(null);
        log.info("Removed channel {}:{}", channel.getId(), channel.getName());
    }

    public void edit(Channel channel, ChannelDTO channelDTO) {
        serverMapper.update(channel, channelDTO);
        channelRepository.save(channel);
        var channelDto = serverMapper.mapToDTO(channel);
        webSocketConnectionService.sendToClientsSeeingChannel(channel.getId(), client -> new ChannelChangeEvent(channelDto));

        //if voice not allowed (anymore), remove all existing users
        if (channel.getVoiceMode() == Channel.VoiceMode.NONE) {
            var clients = webSocketService.getClientsInChannel(channel);
            if (!clients.isEmpty()) {
                log.info("Removing {} clients from channel because voice mode changed to NONE", clients.size());
                clients.forEach(client -> client.leaveChannel());
            }
        }

    }

    /**
     * Every chat currently belongs to a channel, so a chat without one is a bug.
     * Permissions for a chat are checked on its channel.
     *
     * @throws IllegalStateException if the chat has no channel
     */
    public Channel getByChat(Chat chat) {
        return channelRepository.findChannelByChatIs(chat)
                .orElseThrow(() -> new IllegalStateException("Chat " + chat.getId() + " has no channel"));
    }
}
