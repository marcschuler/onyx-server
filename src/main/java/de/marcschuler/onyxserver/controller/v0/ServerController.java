package de.marcschuler.onyxserver.controller.v0;

import de.marcschuler.onyxserver.config.SecurityConfig;
import de.marcschuler.onyxserver.data.file.FileScope;
import de.marcschuler.onyxserver.data.permission.Permission;
import de.marcschuler.onyxserver.dto.ServerPasswordRequest;
import de.marcschuler.onyxserver.dto.data.FileDTO;
import de.marcschuler.onyxserver.dto.data.ServerDTO;
import de.marcschuler.onyxserver.error.ServerNotFoundException;
import de.marcschuler.onyxserver.mapper.ServerMapper;
import de.marcschuler.onyxserver.service.FileService;
import de.marcschuler.onyxserver.service.PermissionService;
import de.marcschuler.onyxserver.service.ServerService;
import de.marcschuler.onyxserver.service.StorageService;
import lombok.RequiredArgsConstructor;
import org.apache.tomcat.util.http.fileupload.FileUploadException;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping(value = "/v0/server/",
        produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
public class ServerController {

    private final ServerService serverService;
    private final PermissionService permissionService;

    private final StorageService storageService;

    private final ServerMapper serverMapper;
    private final FileService fileService;

    @PutMapping("{serverId}")
    public ServerDTO edit(@PathVariable UUID serverId, @RequestBody ServerDTO serverDto, @AuthenticationPrincipal SecurityConfig.AuthenticatedUser authUser) {
        var server = serverService.get(serverId).orElseThrow(() -> new ServerNotFoundException(serverId));
        if (!Objects.equals(server.getName(), serverDto.getName()))
            permissionService.checkControllerAccess(null, Permission.SERVER_MANAGE_NAME);
        // the description is always replaced, see ServerService#update
        permissionService.checkControllerAccess(null, Permission.SERVER_MANAGE_DESCRIPTION);
        var settings = serverDto.getSettings();
        if (settings != null && settings.getReactionEmojis() != null
                && !settings.getReactionEmojis().equals(server.getSettings().getReactionEmojis()))
            permissionService.checkControllerAccess(null, Permission.SERVER_MANAGE_REACTIONS);

        // new files in the description must be uploaded by the editor, the server then takes them over (no owner)
        server = serverService.update(server, serverDto, authUser.user());
        return serverMapper.mapToDTO(server);
    }

    @PutMapping("{serverId}/password")
    public ServerDTO setPassword(@PathVariable UUID serverId, @RequestBody ServerPasswordRequest serverPasswordRequest) {
        permissionService.checkControllerAccess(null, Permission.SERVER_MANAGE_PASSWORD);

        var server = serverService.get(serverId).orElseThrow(() -> new ServerNotFoundException(serverId));
        serverService.setServerPassword(server, serverPasswordRequest.password());
        return serverMapper.mapToDTO(server);
    }

    @PostMapping(value = "{serverId}/icon", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public FileDTO iconUpload(@PathVariable UUID serverId, @RequestParam("file") MultipartFile file) throws IOException {
        permissionService.checkControllerAccess(null, Permission.SERVER_MANAGE_AVATAR);
        var server = serverService.get(serverId).orElseThrow();

        if (!storageService.isImageType(file))
            throw new FileUploadException("Only image files are allowed (jpg,png)");
        // the server icon is owned by the server itself
        var f = fileService.uploadFile(file, null, FileScope.SERVER);
        serverService.setIcon(server, f);
        return serverMapper.mapToDTO(f);
    }

    @DeleteMapping("{serverId}/icon")
    public void iconDelete(@PathVariable UUID serverId) {
        permissionService.checkControllerAccess(null, Permission.SERVER_MANAGE_AVATAR);

        var server = serverService.get(serverId).orElseThrow();
        serverService.setIcon(server, null);
    }

    @GetMapping("{serverId}")
    public ServerDTO get(@PathVariable UUID serverId) {
        return serverMapper.mapToDTO(serverService.get(serverId).orElseThrow(() -> new ServerNotFoundException(serverId)));
    }

}
