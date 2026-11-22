package de.marcschuler.onyxserver.service;

import de.marcschuler.onyxserver.OnyxTest;
import de.marcschuler.onyxserver.TestService;
import de.marcschuler.onyxserver.service.websocket.WebSocketConnectionService;
import de.marcschuler.onyxserver.webclient.messages.client.ClientChangeEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@OnyxTest
@Transactional
class UserServiceTest {

    @Autowired
    private UserService userService;

    @Autowired
    private CryptoService cryptoService;

    @Autowired
    private TestService testService;

    @Autowired
    private StorageService storageService;

    @Autowired
    private FileService fileService;

    @MockitoBean
    private WebSocketConnectionService webSocketConnectionService;

    @Test
    void testUserRecognise() {
        var user = testService.userAdmin();
        assertEquals(user.getId(), userService.findById(user.getId()).orElseThrow().getId());
        assertEquals(user.getId(), userService.findById(cryptoService.generateKeyId(user.getPublicKey())).orElseThrow().getId());
    }

    @Test
    void testBanOfflineUser() {
        var user = testService.userUser();

        userService.ban(user, "Test ban", null, null);

        assertTrue(user.isBanned());
        assertEquals("Test ban", user.getBan().getReason());
        verify(webSocketConnectionService).clientFromKeyId(user.getId());
    }

    @Test
    void testAddAndRemoveGroupUpdatesTheClientsOfTheUser() {
        var user = testService.userUser();
        var group = testService.groupMod();

        userService.addGroup(user, group);
        assertTrue(user.getGroups().contains(group));

        userService.removeGroup(user, group);
        assertFalse(user.getGroups().contains(group));
        assertThrows(IllegalStateException.class, () -> userService.removeGroup(user, group));

        verify(webSocketConnectionService, times(2)).serverStateChanged(user.getId());
    }

    @Test
    void testActivateUpdatesTheClientsOfTheUser() {
        var user = testService.userUser();
        user.setPendingAccess(true);

        userService.activate(user);

        assertFalse(user.isPendingAccess());
        verify(webSocketConnectionService).serverStateChanged(user.getId());
    }

    @Test
    void testTemporaryBanEnds() {
        var user = testService.userUser();

        userService.ban(user, null, Duration.ofHours(1), null);
        assertTrue(user.isBanned(), "ban is running");
        assertNotNull(user.getBan().getBannedUntil());

        user.getBan().setBannedUntil(Instant.now().minusSeconds(1));
        assertFalse(user.isBanned(), "ban has ended");
    }

    @Test
    void testSetUserAvatar() throws Exception {
        var user = testService.userAdmin();
        var multipartFile = new MockMultipartFile(
                "file", "avatar.png", "image/png",
                new ByteArrayInputStream("fake-avatar-data".getBytes()));
        var file = fileService.uploadFile(multipartFile, null);

        userService.setUserAvatar(user, file);

        assertEquals(file.getId(), user.getAvatar().getId());
        verify(webSocketConnectionService).sendToAll(any(ClientChangeEvent.class));
    }

    @Test
    void testRegisterUser() {
        var keyPair = cryptoService.generateKeyPair();
        var user = userService.registerUser("newcomer", keyPair);

        assertNotNull(user.getId());
        assertEquals("newcomer", user.getUsername());
        assertFalse(user.isPendingAccess());
        assertEquals(user.getId(), cryptoService.generateKeyId(keyPair));
        assertTrue(userService.findById(user.getId()).isPresent(), "user is saved");
    }
}
