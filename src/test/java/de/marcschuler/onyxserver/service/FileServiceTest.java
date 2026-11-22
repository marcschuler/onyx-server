package de.marcschuler.onyxserver.service;

import de.marcschuler.onyxserver.OnyxTest;
import de.marcschuler.onyxserver.TestService;
import de.marcschuler.onyxserver.data.User;
import de.marcschuler.onyxserver.data.file.File;
import de.marcschuler.onyxserver.data.file.FileScope;
import de.marcschuler.onyxserver.dto.data.FileDTO;
import de.marcschuler.onyxserver.dto.data.message.FileMessageContentDTO;
import de.marcschuler.onyxserver.dto.data.message.MessageCreationDTO;
import de.marcschuler.onyxserver.error.InvalidMessageException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@OnyxTest
class FileServiceTest {

    @Autowired
    private FileService fileService;

    @Autowired
    private StorageService storageService;

    @Autowired
    private ChatService chatService;

    @Autowired
    private UserService userService;

    @Autowired
    private TestService testService;

    @Test
    void uploadedFileIsUnattachedAndOwned() throws IOException {
        var admin = testService.userAdmin();
        var file = upload(admin, FileScope.UNATTACHED);

        assertEquals(FileScope.UNATTACHED, file.getScope());
        assertTrue(file.isOwnedBy(admin));
        assertFalse(file.isOwnedBy(testService.userUser()));
        assertFalse(file.isOwnedBy(null));
    }

    @Test
    void chatFilesCanNotBeUploadedDirectly() {
        var admin = testService.userAdmin();
        assertThrows(IllegalArgumentException.class, () -> upload(admin, FileScope.CHAT));
    }

    @Test
    void ownerCanAttachFile() throws IOException {
        var admin = testService.userAdmin();
        var chat = testService.channelLobby().getChat();
        var file = upload(admin, FileScope.UNATTACHED);

        fileService.attach(file.getId(), admin, FileScope.CHAT, chat);

        var attached = fileService.get(file.getId()).orElseThrow();
        assertEquals(FileScope.CHAT, attached.getScope());
        assertEquals(chat.getId(), attached.getChat().getId());
        assertTrue(attached.isOwnedBy(admin), "files in a chat still belong to the sender");
    }

    @Test
    void serverTakesOverAttachedFiles() throws IOException {
        var admin = testService.userAdmin();
        var file = upload(admin, FileScope.UNATTACHED);

        fileService.attach(file.getId(), admin, FileScope.SERVER, null);

        var attached = fileService.get(file.getId()).orElseThrow();
        assertEquals(FileScope.SERVER, attached.getScope());
        assertNull(attached.getOwner(), "server-managed files do not belong to any user");
    }

    @Test
    void serverFilesCanNotBeUploadedWithOwner() {
        var admin = testService.userAdmin();
        assertThrows(IllegalArgumentException.class, () -> upload(admin, FileScope.SERVER));
        assertThrows(IllegalArgumentException.class, () -> upload(admin, FileScope.GROUP_ICON));
    }

    @Test
    void otherUsersCanNotAttachFile() throws IOException {
        var file = upload(testService.userUser(), FileScope.UNATTACHED);
        var admin = testService.userAdmin();

        assertThrows(InvalidMessageException.class, () -> fileService.attach(file.getId(), admin, FileScope.SERVER, null));
        assertEquals(FileScope.UNATTACHED, fileService.get(file.getId()).orElseThrow().getScope());
    }

    @Test
    void fileWithoutOwnerCanNotBeAttached() throws IOException {
        var file = upload(null, FileScope.UNATTACHED);
        var admin = testService.userAdmin();

        assertThrows(InvalidMessageException.class, () -> fileService.attach(file.getId(), admin, FileScope.SERVER, null));
    }

    @Test
    void unknownFileCanNotBeAttached() {
        var admin = testService.userAdmin();
        var fileId = UUID.randomUUID();
        assertThrows(InvalidMessageException.class, () -> fileService.attach(fileId, admin, FileScope.SERVER, null));
    }

    @Test
    void attachedFileCanOnlyBeUsedAgainInSameChat() throws IOException {
        var admin = testService.userAdmin();
        var lobby = testService.channelLobby().getChat();
        var otherChat = chatService.chatById(TestService.CHAT_TALKING_I_ID).orElseThrow();
        var file = upload(admin, FileScope.UNATTACHED);
        fileService.attach(file.getId(), admin, FileScope.CHAT, lobby);

        assertDoesNotThrow(() -> fileService.attach(file.getId(), admin, FileScope.CHAT, lobby));
        assertThrows(InvalidMessageException.class, () -> fileService.attach(file.getId(), admin, FileScope.CHAT, otherChat));
        assertThrows(InvalidMessageException.class, () -> fileService.attach(file.getId(), admin, FileScope.SERVER, null));
    }

    @Test
    void deleteUnusedFiles() throws IOException {
        var admin = testService.userAdmin();
        var user = testService.userUser();
        var lobby = testService.channelLobby().getChat();

        var unattached = upload(admin, FileScope.UNATTACHED);

        var oldAvatar = upload(user, FileScope.USER_AVATAR);
        userService.setUserAvatar(user, oldAvatar);
        var avatar = upload(user, FileScope.USER_AVATAR);
        userService.setUserAvatar(user, avatar);

        var sent = upload(admin, FileScope.UNATTACHED);
        sendMessage(admin, sent);

        // two files with the same content share the stored data
        var content = "shared-" + UUID.randomUUID();
        var sharedUnused = upload(admin, FileScope.UNATTACHED, content);
        var sharedSent = upload(admin, FileScope.UNATTACHED, content);
        sendMessage(admin, sharedSent);

        // attached to a chat, but never stored in a message (e.g. a temporary chat)
        var temporary = upload(admin, FileScope.UNATTACHED);
        fileService.attach(temporary.getId(), admin, FileScope.CHAT, lobby);

        var deleted = fileService.deleteUnusedFiles(Instant.now().plusSeconds(60));

        assertEquals(4, deleted);
        assertDeleted(unattached);
        assertDeleted(oldAvatar);
        assertDeleted(temporary);
        assertTrue(fileService.get(sharedUnused.getId()).isEmpty());
        assertTrue(Files.exists(storageService.filePath(sharedSent.getHash())), "data is still used by another file");
        assertKept(avatar);
        assertKept(sent);
        assertKept(sharedSent);
    }

    @Test
    void recentUnusedFilesAreKept() throws IOException {
        var file = upload(testService.userAdmin(), FileScope.UNATTACHED);

        var deleted = fileService.deleteUnusedFiles(Instant.now().minus(Duration.ofHours(1)));

        assertEquals(0, deleted);
        assertKept(file);
    }

    private File upload(User owner, FileScope scope) throws IOException {
        return upload(owner, scope, "content-" + UUID.randomUUID());
    }

    private File upload(User owner, FileScope scope, String content) throws IOException {
        var multipartFile = new MockMultipartFile("file", "test.txt", "text/plain", content.getBytes());
        return fileService.uploadFile(multipartFile, owner, scope);
    }

    private void sendMessage(User user, File file) {
        var fileDto = new FileDTO();
        fileDto.setId(file.getId());
        var fileContent = new FileMessageContentDTO();
        fileContent.setFile(fileDto);
        var message = new MessageCreationDTO();
        message.setContent(List.of(fileContent));
        chatService.createMessage(testService.channelLobby().getChat(), user, message);
    }

    private void assertDeleted(File file) {
        assertTrue(fileService.get(file.getId()).isEmpty(), file.getFilename() + " is deleted");
        assertFalse(Files.exists(storageService.filePath(file.getHash())), "data of " + file.getId() + " is deleted");
    }

    private void assertKept(File file) {
        assertTrue(fileService.get(file.getId()).isPresent(), file.getId() + " is kept");
        assertTrue(Files.exists(storageService.filePath(file.getHash())), "data of " + file.getId() + " is kept");
    }
}
