package de.marcschuler.onyxserver.controller.v0;


import de.marcschuler.onyxserver.config.SecurityConfig;
import de.marcschuler.onyxserver.data.User;
import de.marcschuler.onyxserver.data.file.PreviewFormat;
import de.marcschuler.onyxserver.dto.data.FileDTO;
import de.marcschuler.onyxserver.mapper.ServerMapper;
import de.marcschuler.onyxserver.service.FileAccessService;
import de.marcschuler.onyxserver.service.FileService;
import de.marcschuler.onyxserver.service.PreviewCachedStorageService;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.UUID;

@RestController
@RequestMapping(value = "/v0/storage/",
        produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
public class StorageController {

    private final PreviewCachedStorageService storageService;

    private final ServerMapper serverMapper;
    private final FileService fileService;
    private final FileAccessService fileAccessService;

    /**
     * Downloads a file. Only possible if the user can see what the file is attached to, see {@link FileAccessService}
     */
    @GetMapping(value = "{fileId}/download", produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public ResponseEntity<byte[]> file(@PathVariable UUID fileId, @AuthenticationPrincipal SecurityConfig.AuthenticatedUser authUser) throws IOException {
        var file = fileAccessService.getReadable(fileId, userOf(authUser));
        return storageService.buildResponse(file);
    }

    @GetMapping("{fileId}/preview/{format}")
    public ResponseEntity<byte[]> filePreview(@PathVariable UUID fileId, @PathVariable PreviewFormat format, @AuthenticationPrincipal SecurityConfig.AuthenticatedUser authUser) {
        var file = fileAccessService.getReadable(fileId, userOf(authUser));
        return storageService.buildPreviewResponse(file, format);
    }

    /**
     * Uploads a file. It is only visible to the uploader until it is attached, e.g. by sending it in a message
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public FileDTO uploadFile(@RequestParam("file") MultipartFile file, @AuthenticationPrincipal SecurityConfig.AuthenticatedUser authUser) throws IOException {
        if (authUser == null)
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Not authenticated");
        var f = fileService.uploadFile(file, authUser.user());
        return serverMapper.mapToDTO(f);
    }

    private static @Nullable User userOf(SecurityConfig.@Nullable AuthenticatedUser authUser) {
        return authUser != null ? authUser.user() : null;
    }
}
