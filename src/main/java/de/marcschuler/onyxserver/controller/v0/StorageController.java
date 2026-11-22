package de.marcschuler.onyxserver.controller.v0;


import com.nimbusds.jose.JOSEException;
import de.marcschuler.onyxserver.config.SecurityConfig;
import de.marcschuler.onyxserver.data.User;
import de.marcschuler.onyxserver.data.file.File;
import de.marcschuler.onyxserver.data.file.FileScope;
import de.marcschuler.onyxserver.data.file.PreviewFormat;
import de.marcschuler.onyxserver.dto.data.FileDTO;
import de.marcschuler.onyxserver.mapper.ServerMapper;
import de.marcschuler.onyxserver.service.*;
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
import java.text.ParseException;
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
    private final ChannelService channelService;
    private final AuthService authService;

    /**
     * Downloads a file. Only possible if the user can see what the file is attached to, see {@link FileAccessService},
     * or with a file token ({@link FileDTO#getAccessJwt()}) for exactly this file
     */
    @GetMapping(value = "{fileId}/download", produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public ResponseEntity<byte[]> file(@PathVariable UUID fileId,
                                       @RequestParam(value = "token", required = false) @Nullable String token,
                                       @AuthenticationPrincipal SecurityConfig.AuthenticatedUser authUser) throws IOException {
        return storageService.buildResponse(readable(fileId, token, authUser));
    }

    @GetMapping("{fileId}/preview/{format}")
    public ResponseEntity<byte[]> filePreview(@PathVariable UUID fileId, @PathVariable PreviewFormat format,
                                              @RequestParam(value = "token", required = false) @Nullable String token,
                                              @AuthenticationPrincipal SecurityConfig.AuthenticatedUser authUser) {
        return storageService.buildPreviewResponse(readable(fileId, token, authUser), format);
    }

    /**
     * A bearer token takes precedence. Without one, a file token in the query is accepted if it was issued for this file
     */
    private File readable(UUID fileId, @Nullable String token, SecurityConfig.@Nullable AuthenticatedUser authUser) {
        if (authUser != null || token == null)
            return fileAccessService.getReadable(fileId, userOf(authUser));

        UUID tokenFileId;
        try {
            tokenFileId = authService.verifyFileJWT(token);
        } catch (JOSEException | ParseException | SecurityException e) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid or expired file token");
        }
        if (!tokenFileId.equals(fileId))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "File token was issued for a different file");
        return fileService.get(fileId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "File not found"));
    }

    /**
     * Uploads a file. It is only visible to the uploader until it is attached, e.g. by sending it in a message
     *
     * @param channelId the channel the file is meant for, if any. Channels can allow larger files;
     *                  without it the server-wide upload size applies
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public FileDTO uploadFile(@RequestParam("file") MultipartFile file,
                              @RequestParam(value = "channelId", required = false) @Nullable UUID channelId,
                              @AuthenticationPrincipal SecurityConfig.AuthenticatedUser authUser) throws IOException {
        if (authUser == null)
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Not authenticated");
        var channel = channelId != null
                ? channelService.get(channelId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Channel not found"))
                : null;
        var f = fileService.uploadFile(file, authUser.user(), FileScope.UNATTACHED, channel);
        return serverMapper.mapToDTO(f);
    }

    private static @Nullable User userOf(SecurityConfig.@Nullable AuthenticatedUser authUser) {
        return authUser != null ? authUser.user() : null;
    }
}
