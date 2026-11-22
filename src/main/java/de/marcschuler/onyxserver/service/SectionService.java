package de.marcschuler.onyxserver.service;

import de.marcschuler.onyxserver.Util;
import de.marcschuler.onyxserver.data.Section;
import de.marcschuler.onyxserver.data.Server;
import de.marcschuler.onyxserver.dto.SectionCreateDTO;
import de.marcschuler.onyxserver.dto.data.SectionDTO;
import de.marcschuler.onyxserver.mapper.ServerMapper;
import de.marcschuler.onyxserver.repository.SectionRepository;
import de.marcschuler.onyxserver.repository.ServerRepository;
import de.marcschuler.onyxserver.service.websocket.WebSocketConnectionService;
import de.marcschuler.onyxserver.service.websocket.WebSocketService;
import de.marcschuler.onyxserver.webclient.WebClient;
import de.marcschuler.onyxserver.webclient.messages.section.SectionChangeEvent;
import de.marcschuler.onyxserver.webclient.messages.section.SectionMoveEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class SectionService {
    private final WebSocketConnectionService webSocketConnectionService;
    private final WebSocketService webSocketService;

    private final SectionRepository sectionRepository;

    private final ServerMapper serverMapper;
    private final ServerRepository serverRepository;
    private final PermissionOverwriteService permissionOverwriteService;

    public Optional<Section> findById(UUID id) {
        return sectionRepository.findById(id);
    }

    public Section create(Server server, SectionCreateDTO sectionCreateDTO) {
        var section = serverMapper.mapFromDTO(sectionCreateDTO);
        server.getSections().add(section);
        serverRepository.save(server);

        // the clients that can see the section get a SectionCreateEvent
        webSocketConnectionService.serverStateChanged(null);

        return section;
    }

    public void delete(Section section) {
        log.info("Deleting section {}", section.getId());
        // otherwise clients stay in channels that don't exist anymore
        section.getChannels().forEach(channel ->
                webSocketService.getClientsInChannel(channel).forEach(WebClient::leaveChannel));
        permissionOverwriteService.deleteAllOf(section);
        section.getServer().getSections().removeIf(s -> s == section);
        serverRepository.save(section.getServer());

        // the clients that could see the section get a delete for its channels and the section
        webSocketConnectionService.serverStateChanged(null);
    }

    public void order(Section section, int newOrder) {
        var server = section.getServer();
        Util.reorder(server.getSections(), section, newOrder);
        serverRepository.save(server);

        // directly, not as event: the states must have the new order before the move is sent
        webSocketService.updateAllClientServerState();
        // the order among the sections the client sees, not of the server
        webSocketConnectionService.sendToClientsSeeingSection(section.getId(), client ->
                new SectionMoveEvent(section.getId(), client.getServerState().sectionOrder(section.getId())));
    }


    public void update(Section section, SectionDTO sectionDto) {
        log.info("Updating section {}", section.getName());
        serverMapper.update(section, sectionDto);
        this.sectionRepository.save(section);
        // per client: the section contains its channels, but only the visible ones may be sent
        webSocketConnectionService.sendToClientsSeeingSection(section.getId(), client -> {
            var visibleChannels = client.getServerState().getSections().get(section.getId());
            var dto = serverMapper.mapToDTO(section);
            if (dto.getChannels() != null)
                dto.setChannels(dto.getChannels().stream()
                        .filter(channel -> visibleChannels.contains(channel.getId()))
                        .toList());
            return new SectionChangeEvent(dto);
        });
    }

    public Optional<Section> get(UUID id) {
        return sectionRepository.findById(id);
    }
}
