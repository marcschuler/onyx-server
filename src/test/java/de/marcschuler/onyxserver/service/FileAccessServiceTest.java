package de.marcschuler.onyxserver.service;

import de.marcschuler.onyxserver.data.Channel;
import de.marcschuler.onyxserver.data.Chat;
import de.marcschuler.onyxserver.data.Section;
import de.marcschuler.onyxserver.data.User;
import de.marcschuler.onyxserver.data.file.File;
import de.marcschuler.onyxserver.data.file.FileScope;
import de.marcschuler.onyxserver.data.permission.Permission;
import de.marcschuler.onyxserver.error.webclient.PermissionDeniedException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FileAccessServiceTest {

    private final FileService fileService = mock(FileService.class);
    private final ChannelService channelService = mock(ChannelService.class);
    private final PermissionService permissionService = mock(PermissionService.class);
    private final FileAccessService fileAccessService = new FileAccessService(fileService, channelService, permissionService);

    private final User owner = user("owner");
    private final User other = user("other");

    @Test
    void unattachedFileIsOnlyVisibleToOwner() {
        var file = file(FileScope.UNATTACHED, owner);

        assertTrue(fileAccessService.canRead(owner, file));
        assertFalse(fileAccessService.canRead(other, file));
        assertFalse(fileAccessService.canRead(other, file(FileScope.UNATTACHED, null)), "files without owner are hidden");
    }

    @ParameterizedTest
    @EnumSource(value = FileScope.class, names = {"SERVER", "USER_AVATAR", "GROUP_ICON"})
    void serverUserAndGroupFilesAreVisibleToEveryone(FileScope scope) {
        assertTrue(fileAccessService.canRead(other, file(scope, owner)));
        assertTrue(fileAccessService.canRead(other, file(scope, null)));
    }

    @Test
    void chatFileIsVisibleToUsersThatCanReadTheChat() {
        var section = new Section();
        var channel = new Channel();
        channel.setSection(section);
        var chat = new Chat();
        chat.setId(UUID.randomUUID());
        when(channelService.getByChat(chat)).thenReturn(Optional.of(channel));
        doThrow(new PermissionDeniedException("denied", Permission.CHANNEL_MESSAGE_READ))
                .when(permissionService).verifyAccess(same(other), any(), any(), eq(Permission.CHANNEL_MESSAGE_READ));

        var file = file(FileScope.CHAT, owner);
        file.setChat(chat);

        assertTrue(fileAccessService.canRead(owner, file));
        assertFalse(fileAccessService.canRead(other, file));
    }

    @Test
    void getReadableRequiresAuthentication() {
        var fileId = UUID.randomUUID();
        var ex = assertThrows(ResponseStatusException.class, () -> fileAccessService.getReadable(fileId, null));
        assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatusCode());
    }

    @Test
    void getReadableAnswersHiddenAndUnknownFilesTheSame() {
        var file = file(FileScope.UNATTACHED, owner);
        when(fileService.get(file.getId())).thenReturn(Optional.of(file));
        var unknownId = UUID.randomUUID();
        when(fileService.get(unknownId)).thenReturn(Optional.empty());

        assertSame(file, fileAccessService.getReadable(file.getId(), owner));
        var hidden = assertThrows(ResponseStatusException.class, () -> fileAccessService.getReadable(file.getId(), other));
        var unknown = assertThrows(ResponseStatusException.class, () -> fileAccessService.getReadable(unknownId, other));
        assertEquals(HttpStatus.NOT_FOUND, hidden.getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, unknown.getStatusCode());
    }

    @Test
    void checkReadThrowsForHiddenFiles() {
        var file = file(FileScope.UNATTACHED, owner);

        assertDoesNotThrow(() -> fileAccessService.checkRead(owner, file));
        var hidden = assertThrows(ResponseStatusException.class, () -> fileAccessService.checkRead(other, file));
        assertEquals(HttpStatus.NOT_FOUND, hidden.getStatusCode());
        var anonymous = assertThrows(ResponseStatusException.class, () -> fileAccessService.checkRead(null, file));
        assertEquals(HttpStatus.UNAUTHORIZED, anonymous.getStatusCode());
    }

    private static User user(String id) {
        var user = new User();
        user.setId(id);
        return user;
    }

    private static File file(FileScope scope, User owner) {
        var file = new File();
        file.setId(UUID.randomUUID());
        file.setScope(scope);
        file.setOwner(owner);
        return file;
    }
}
