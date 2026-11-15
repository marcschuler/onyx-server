package de.marcschuler.onyxserver.controller.v0;

import de.marcschuler.onyxserver.config.SecurityConfig;
import de.marcschuler.onyxserver.data.file.FileScope;
import de.marcschuler.onyxserver.data.permission.Permission;
import de.marcschuler.onyxserver.dto.InviteResponseDto;
import de.marcschuler.onyxserver.dto.KickRequestDTO;
import de.marcschuler.onyxserver.dto.data.FileDTO;
import de.marcschuler.onyxserver.dto.data.GroupDTO;
import de.marcschuler.onyxserver.dto.data.UserExtendedDTO;
import de.marcschuler.onyxserver.mapper.GroupMapper;
import de.marcschuler.onyxserver.mapper.ServerMapper;
import de.marcschuler.onyxserver.service.*;
import de.marcschuler.onyxserver.service.websocket.WebSocketConnectionService;
import jakarta.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import org.apache.tomcat.util.http.fileupload.FileUploadException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping(value = "/v0/user/",
        produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final GroupService groupService;
    private final InviteService inviteService;

    private final PermissionService permissionService;
    private final StorageService storageService;

    private final ServerMapper serverMapper;
    private final GroupMapper groupMapper;
    private final WebSocketConnectionService webSocketConnectionService;
    private final FileService fileService;
    private final FileAccessService fileAccessService;

    @GetMapping
    public List<UserExtendedDTO> users() {
        return userService.all()
                .stream().map(serverMapper::mapToDTOExtended)
                .toList();
    }

    @PutMapping("{id}/invite")
    public InviteResponseDto invite(@PathVariable String id, @RequestBody String inviteCode, @AuthenticationPrincipal SecurityConfig.AuthenticatedUser authUser) {
        if (!authUser.user().getId().equals(id))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot enter an invite code for another user");

        var invite = inviteService.enterInviteCode(authUser.user(), inviteCode);
        return new InviteResponseDto(invite.getTitle());
    }

    @PutMapping("{id}/kick/channel")
    public void kickFromChannel(@PathVariable String id, @RequestBody KickRequestDTO kickRequestDTO, @AuthenticationPrincipal SecurityConfig.AuthenticatedUser authUser) {
        var client = webSocketConnectionService.clientFromKeyId(id).orElseThrow();
        permissionService.checkClientAccess(client, client.getChannel(), Permission.CHANNEL_USER_KICK);
        client.leaveChannel();
    }


    @PutMapping("{id}/kick/server")
    public void kickFromServer(@PathVariable String id, @RequestBody KickRequestDTO kickRequestDTO, @AuthenticationPrincipal SecurityConfig.AuthenticatedUser authUser) {
        var client = webSocketConnectionService.clientFromKeyId(id).orElseThrow();
        permissionService.checkClientAccess(client, client.getChannel(), Permission.USER_KICK);
        client.kick(kickRequestDTO.getReason(), kickRequestDTO.getMessage());
    }

    @PutMapping("{id}/state/ban")
    public UserExtendedDTO ban(@PathVariable String id, @RequestBody(required = false) @Nullable String message, @AuthenticationPrincipal SecurityConfig.AuthenticatedUser authUser) {
        permissionService.checkControllerAccess(null, null, Permission.USER_BAN);

        var user = userService.findById(id).orElseThrow();
        userService.ban(user, message, authUser.user());
        return serverMapper.mapToDTOExtended(user);
    }

    @PutMapping("{id}/state/unban")
    public UserExtendedDTO unban(@PathVariable String id) {
        permissionService.checkControllerAccess(null, null, Permission.USER_UNBAN);

        var user = userService.findById(id).orElseThrow();
        userService.unban(user);
        return serverMapper.mapToDTOExtended(user);
    }

    @PutMapping("{id}/state/active")
    public UserExtendedDTO active(@PathVariable String id) {
        permissionService.checkControllerAccess(null, null, Permission.USER_ACTIVATE);
        var user = userService.findById(id).orElseThrow();
        user.setPendingAccess(false);
        userService.save(user);
        return serverMapper.mapToDTOExtended(user);
    }


    @PutMapping("{id}/groups/{groupId}")
    public List<GroupDTO> groupsPut(@PathVariable String id, @PathVariable UUID groupId) {
        permissionService.checkControllerAccess(null, null, Permission.USER_GROUP);

        var user = userService.findById(id).orElseThrow();
        var group = groupService.get(groupId).orElseThrow();
        user.getGroups().add(group);
        userService.save(user);
        return groupMapper.mapToDTO(user.getGroups());
    }

    @DeleteMapping("{id}/groups/{groupId}")
    public List<GroupDTO> groupsDelete(@PathVariable String id, @PathVariable UUID groupId) {
        permissionService.checkControllerAccess(null, null, Permission.USER_GROUP);

        var user = userService.findById(id).orElseThrow();
        var group = groupService.get(groupId).orElseThrow();
        if (!user.getGroups().remove(group)) {
            throw new IllegalStateException("User is not in group");
        }
        userService.save(user);
        return groupMapper.mapToDTO(user.getGroups());
    }

    @GetMapping(value = "{id}/avatar", produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public ResponseEntity<byte[]> avatar(@PathVariable String id, @AuthenticationPrincipal SecurityConfig.AuthenticatedUser authUser) throws IOException {
        var user = userService.findById(id).orElseThrow();
        var file = user.getAvatar();
        if (file == null)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        fileAccessService.checkRead(authUser != null ? authUser.user() : null, file);
        return storageService.buildResponse(file);
    }


    @PostMapping(value = "{id}/profile/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public FileDTO avatarUpload(@PathVariable String id, @RequestParam("file") MultipartFile file, @AuthenticationPrincipal SecurityConfig.AuthenticatedUser authUser) throws IOException {
        if (authUser.user().getId().equals(id)) {
            permissionService.checkControllerAccess(null, null, Permission.SELF_AVATAR);
        } else {
            permissionService.checkControllerAccess(null, null, Permission.USER_AVATAR);
        }

        if (!storageService.isImageType(file))
            throw new FileUploadException("Only image files are allowed (jpg,png)");
        var user = userService.findById(id).orElseThrow();
        // the avatar is owned by the user it belongs to, even if uploaded by an admin
        var f = fileService.uploadFile(file, user, FileScope.USER_AVATAR);
        userService.setUserAvatar(user, f);
        return serverMapper.mapToDTO(f);
    }


    @DeleteMapping("{id}/avatar")
    public void avatarDelete(@PathVariable String id, @AuthenticationPrincipal SecurityConfig.AuthenticatedUser authUser) {
        if (authUser.user().getId().equals(id)) {
            // no check. users should be allowed anytime to delete their avatar
        } else {
            permissionService.checkControllerAccess(null, null, Permission.USER_AVATAR);
        }

        var user = userService.findById(id).orElseThrow();

        if (user.getAvatar() == null)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User has no avatar");

        userService.setUserAvatar(user, null);
    }
}
