package de.marcschuler.onyxserver.service;

import de.marcschuler.onyxserver.OnyxTest;
import de.marcschuler.onyxserver.TestService;
import de.marcschuler.onyxserver.data.file.FileScope;
import de.marcschuler.onyxserver.data.message.MarkdownMessageContent;
import de.marcschuler.onyxserver.dto.data.FileDTO;
import de.marcschuler.onyxserver.dto.data.ServerDTO;
import de.marcschuler.onyxserver.dto.data.message.FileMessageContentDTO;
import de.marcschuler.onyxserver.dto.data.message.MarkdownMessageContentDTO;
import de.marcschuler.onyxserver.error.InvalidMessageException;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@OnyxTest
@Slf4j
class ServerServiceTest {

    @Autowired
    private ServerService serverService;

    @Autowired
    private TestService testService;

    @Autowired
    private StorageService storageService;

    @Autowired
    private FileService fileService;

    @Test
    void testDefaultServer() {
        var server = serverService.defaultServer();
        assertEquals("Onyx Server", server.getName());
        assertNotNull(server.getId());
    }

    @Test
    void testAll() {
        var servers = serverService.all();
        assertEquals(1, servers.size());
        assertEquals("Onyx Server", servers.getFirst().getName());
    }

    @Test
    void testGet() {
        var server = serverService.get(TestService.SERVER_ID);
        assertTrue(server.isPresent());
        assertEquals("Onyx Server", server.get().getName());
    }

    @Test
    void testGetNotFound() {
        var server = serverService.get(UUID.randomUUID());
        assertTrue(server.isEmpty());
    }

    @Test
    @Transactional
    void testUpdateName() {
        var server = serverService.get(TestService.SERVER_ID).orElseThrow();
        var dto = new ServerDTO();
        dto.setId(server.getId());
        dto.setName("Updated Server");

        var updated = serverService.update(server, dto, testService.userAdmin());
        assertEquals("Updated Server", updated.getName());

        var reloaded = serverService.get(TestService.SERVER_ID).orElseThrow();
        assertEquals("Updated Server", reloaded.getName());
    }

    @Test
    @Transactional
    void testUpdateDescription() {
        var server = serverService.get(TestService.SERVER_ID).orElseThrow();
        var dto = new ServerDTO();
        dto.setId(server.getId());
        dto.setName(server.getName());

        var desc = new MarkdownMessageContentDTO();
        desc.setText("New description");
        dto.setDescription(List.of(desc));

        var updated = serverService.update(server, dto, testService.userAdmin());
        assertNotNull(updated.getDescription());
        assertEquals(1, updated.getDescription().size());
        assertEquals("New description", ((MarkdownMessageContent) updated.getDescription().get(0)).getText());
    }

    @Test
    @Transactional
    void testUpdateDescriptionAttachesFiles() throws Exception {
        var admin = testService.userAdmin();
        var server = serverService.get(TestService.SERVER_ID).orElseThrow();
        var file = fileService.uploadFile(new MockMultipartFile(
                "file", "banner.png", "image/png", "banner".getBytes()), admin);

        var dto = new ServerDTO();
        dto.setId(server.getId());
        dto.setName(server.getName());
        dto.setDescription(List.of(fileContent(file.getId())));

        serverService.update(server, dto, admin);
        var attached = fileService.get(file.getId()).orElseThrow();
        assertEquals(FileScope.SERVER, attached.getScope());
        assertNull(attached.getOwner(), "the description is server-managed, its files do not belong to the editor");

        // saving the description again keeps its files
        assertDoesNotThrow(() -> serverService.update(server, dto, admin));
        assertEquals(FileScope.SERVER, fileService.get(file.getId()).orElseThrow().getScope());
    }

    @Test
    @Transactional
    void testUpdateDescriptionWithFileOfOtherUserFails() throws Exception {
        var server = serverService.get(TestService.SERVER_ID).orElseThrow();
        var file = fileService.uploadFile(new MockMultipartFile(
                "file", "foreign.png", "image/png", "foreign".getBytes()), testService.userUser());

        var dto = new ServerDTO();
        dto.setId(server.getId());
        dto.setName(server.getName());
        dto.setDescription(List.of(fileContent(file.getId())));

        var admin = testService.userAdmin();
        assertThrows(InvalidMessageException.class, () -> serverService.update(server, dto, admin));
        assertEquals(FileScope.UNATTACHED, fileService.get(file.getId()).orElseThrow().getScope());
    }

    private static FileMessageContentDTO fileContent(UUID fileId) {
        var fileDto = new FileDTO();
        fileDto.setId(fileId);
        var content = new FileMessageContentDTO();
        content.setFile(fileDto);
        return content;
    }

    @Test
    @Transactional
    void testUpdateDescriptionNull() {
        var server = serverService.get(TestService.SERVER_ID).orElseThrow();
        var dto = new ServerDTO();
        dto.setId(server.getId());
        dto.setName(server.getName());
        dto.setDescription(null);

        var updated = serverService.update(server, dto, testService.userAdmin());
        assertNotNull(updated.getDescription());
        assertTrue(updated.getDescription().isEmpty());
    }

    @Test
    @Transactional
    void testSave() {
        var server = serverService.get(TestService.SERVER_ID).orElseThrow();
        server.setName("Saved Server");
        serverService.save(server);

        var reloaded = serverService.get(TestService.SERVER_ID).orElseThrow();
        assertEquals("Saved Server", reloaded.getName());
    }

    @Test
    @Transactional
    void testSetIcon() throws Exception {
        var server = serverService.get(TestService.SERVER_ID).orElseThrow();
        assertNull(server.getIcon());

        var multipartFile = new MockMultipartFile(
                "file", "icon.png", "image/png",
                new ByteArrayInputStream("fake-icon-data".getBytes()));
        var file = fileService.uploadFile(multipartFile, null);

        serverService.setIcon(server, file);

        var reloaded = serverService.get(TestService.SERVER_ID).orElseThrow();
        assertNotNull(reloaded.getIcon());
        assertEquals(file.getId(), reloaded.getIcon().getId());
    }

}
