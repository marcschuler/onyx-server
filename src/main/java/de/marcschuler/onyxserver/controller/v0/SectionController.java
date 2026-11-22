package de.marcschuler.onyxserver.controller.v0;

import de.marcschuler.onyxserver.data.Channel;
import de.marcschuler.onyxserver.data.permission.Permission;
import de.marcschuler.onyxserver.dto.SectionCreateDTO;
import de.marcschuler.onyxserver.dto.data.SectionDTO;
import de.marcschuler.onyxserver.error.webclient.PermissionDeniedException;
import de.marcschuler.onyxserver.mapper.ServerMapper;
import de.marcschuler.onyxserver.service.PermissionService;
import de.marcschuler.onyxserver.service.SectionService;
import de.marcschuler.onyxserver.service.ServerService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping(value = "/v0/section", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
public class SectionController implements OrderableController {

    private final ServerService serverService;
    private final SectionService sectionService;
    private final PermissionService permissionService;

    private final ServerMapper serverMapper;

    @GetMapping("{id}")
    /**
     * The section with the channels the user can see. Visible like in the server state: with SECTION_VIEW
     * or if at least one of its channels is visible
     */
    public SectionDTO section(@PathVariable UUID id) {
        var section = sectionService.get(id).orElseThrow();
        var visibleChannels = section.getChannels().stream()
                .filter(channel -> canView(channel))
                .map(Channel::getId)
                .collect(Collectors.toSet());
        if (visibleChannels.isEmpty())
            permissionService.checkControllerAccess(section, null, Permission.SECTION_VIEW);

        var dto = serverMapper.mapToDTO(section);
        if (dto.getChannels() != null)
            dto.setChannels(dto.getChannels().stream()
                    .filter(channel -> visibleChannels.contains(channel.getId()))
                    .toList());
        return dto;
    }

    private boolean canView(Channel channel) {
        try {
            permissionService.checkControllerAccess(channel, Permission.CHANNEL_VIEW);
            return true;
        } catch (PermissionDeniedException e) {
            return false;
        }
    }

    @PostMapping
    public SectionDTO create(@RequestBody SectionCreateDTO sectionCreateDTO) {
        permissionService.checkControllerAccess(null,null, Permission.SERVER_SECTION_CREATE);

        var server = serverService.defaultServer();
        return serverMapper.mapToDTO(sectionService.create(server, sectionCreateDTO));
    }

    @PutMapping("{sectionId}")
    public SectionDTO edit(@RequestBody SectionDTO sectionDto, @PathVariable UUID sectionId) {
        var section = sectionService.findById(sectionId).orElseThrow();
        permissionService.checkControllerAccess(section,null, Permission.SECTION_EDIT);
        sectionService.update(section, sectionDto);
        return serverMapper.mapToDTO(section);
    }

    @Override
    public void order(UUID id, int newOrder) {
        permissionService.checkControllerAccess(null,null, Permission.SERVER_SECTION_MOVE);

        var section = sectionService.get(id).orElseThrow();
        sectionService.order(section, newOrder);
    }

    @DeleteMapping("{sectionId}")
    public void delete(@PathVariable UUID sectionId) {
        var section = sectionService.get(sectionId).orElseThrow();

        permissionService.checkControllerAccess(section,null, Permission.SECTION_DELETE);

        sectionService.delete(section);
    }


}
