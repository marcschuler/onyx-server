package de.marcschuler.onyxserver.controller.v0;

import de.marcschuler.onyxserver.OnyxTest;
import de.marcschuler.onyxserver.TestService;
import de.marcschuler.onyxserver.data.User;
import de.marcschuler.onyxserver.data.message.Message;
import de.marcschuler.onyxserver.dto.BanRequestDTO;
import de.marcschuler.onyxserver.dto.GroupCreateDTO;
import de.marcschuler.onyxserver.dto.SectionCreateDTO;
import de.marcschuler.onyxserver.dto.ServerPasswordRequest;
import de.marcschuler.onyxserver.dto.data.InviteDTO;
import de.marcschuler.onyxserver.dto.data.message.MarkdownMessageContentDTO;
import de.marcschuler.onyxserver.dto.data.message.MessageCreationDTO;
import de.marcschuler.onyxserver.repository.ChannelRepository;
import de.marcschuler.onyxserver.repository.UserRepository;
import de.marcschuler.onyxserver.service.ChatService;
import de.marcschuler.onyxserver.service.websocket.WebSocketConnectionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Controllers deny what the permission overwrites of sql/base.sql don't allow.
 * The user "marc-mod" ({@link TestService#userUser()}) starts without groups, so only @everyone applies:
 * see, join and chat in channels except Team, nothing else.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@OnyxTest
class PermissionEnforcementTest {

    @LocalServerPort
    private int port;

    @Autowired
    private TestService testService;
    @Autowired
    private ChatService chatService;
    @Autowired
    private ChannelRepository channelRepository;
    @Autowired
    private UserRepository userRepository;

    @MockitoBean
    private WebSocketConnectionService webSocketConnectionService;

    private RestClient user;
    private RestClient admin;

    @BeforeEach
    void setUp() {
        user = client(testService.userUser());
        admin = client(testService.userAdmin());
    }

    /*
        Server, sections, channels, groups, invites
     */

    @Test
    void userCannotManageTheServer() {
        assertForbidden(() -> user.put()
                .uri("/v0/server/{id}/password", TestService.SERVER_ID)
                .body(new ServerPasswordRequest("secret"))
                .retrieve().toBodilessEntity());
        assertForbidden(() -> user.post()
                .uri("/v0/section")
                .body(new SectionCreateDTO("not allowed"))
                .retrieve().toBodilessEntity());
        assertForbidden(() -> user.post()
                .uri("/v0/group")
                .body(new GroupCreateDTO("not allowed", null, false, false))
                .retrieve().toBodilessEntity());

        var invite = new InviteDTO();
        invite.setCode("not-allowed");
        invite.setTitle("not allowed");
        invite.setEndDate(LocalDateTime.now().plusDays(1));
        invite.setGroups(List.of());
        assertForbidden(() -> user.post()
                .uri("/v0/server/{id}/invites", TestService.SERVER_ID)
                .body(invite)
                .retrieve().toBodilessEntity());
    }

    @Test
    void userCannotDeleteChannels() {
        assertForbidden(() -> user.delete()
                .uri("/v0/channel/{id}", TestService.CHANNEL_LOBBY_ID)
                .retrieve().toBodilessEntity());

        assertTrue(channelRepository.findById(TestService.CHANNEL_LOBBY_ID).isPresent());
    }

    /*
        Users
     */

    @Test
    void userCannotModerate() {
        assertForbidden(() -> user.put()
                .uri("/v0/user/{id}/state/ban", TestService.USER_ADMIN_ID)
                .body(new BanRequestDTO())
                .retrieve().toBodilessEntity());
        assertForbidden(() -> user.put()
                .uri("/v0/user/{id}/groups/{groupId}", TestService.USER_USER_ID, TestService.GROUP_ADMIN_ID)
                .retrieve().toBodilessEntity());

        var stored = userRepository.findById(TestService.USER_USER_ID).orElseThrow();
        assertTrue(stored.getGroups().isEmpty(), "user did not give themself a group");
        assertFalse(userRepository.findById(TestService.USER_ADMIN_ID).orElseThrow().isBanned());
    }

    @Test
    void temporaryBanPermissionDoesNotAllowPermanentBans() {
        testService.addGroup(testService.userUser(), testService.groupMod());

        assertForbidden(() -> user.put()
                .uri("/v0/user/{id}/state/ban", TestService.USER_ADMIN_ID)
                .body(new BanRequestDTO())
                .retrieve().toBodilessEntity());
    }

    @Test
    void temporaryBanPermissionAllowsTemporaryBans() {
        testService.addGroup(testService.userUser(), testService.groupMod());
        var request = new BanRequestDTO();
        request.setDuration(Duration.ofMinutes(10));

        user.put()
                .uri("/v0/user/{id}/state/ban", TestService.USER_ADMIN_ID)
                .body(request)
                .retrieve().toBodilessEntity();

        assertTrue(userRepository.findById(TestService.USER_ADMIN_ID).orElseThrow().isBanned());
    }

    @Test
    void userCannotBanTemporary() {
        var request = new BanRequestDTO();
        request.setDuration(Duration.ofMinutes(10));

        assertForbidden(() -> user.put()
                .uri("/v0/user/{id}/state/ban", TestService.USER_ADMIN_ID)
                .body(request)
                .retrieve().toBodilessEntity());
    }

    @Test
    void nobodyUploadsAnAvatarForSomeoneElse() {
        assertForbidden(() -> admin.post()
                .uri("/v0/user/{id}/profile/avatar", TestService.USER_USER_ID)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(avatar())
                .retrieve().toBodilessEntity());
    }

    @Test
    void onlyModeratorsRemoveAvatarsOfOthers() {
        admin.post()
                .uri("/v0/user/{id}/profile/avatar", TestService.USER_ADMIN_ID)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(avatar())
                .retrieve().toBodilessEntity();

        assertForbidden(() -> user.delete()
                .uri("/v0/user/{id}/avatar", TestService.USER_ADMIN_ID)
                .retrieve().toBodilessEntity());
        assertNotNull(userRepository.findById(TestService.USER_ADMIN_ID).orElseThrow().getAvatar());
    }

    @Test
    void userUploadsAndRemovesTheirOwnAvatar() {
        user.post()
                .uri("/v0/user/{id}/profile/avatar", TestService.USER_USER_ID)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(avatar())
                .retrieve().toBodilessEntity();
        assertNotNull(userRepository.findById(TestService.USER_USER_ID).orElseThrow().getAvatar());

        user.delete()
                .uri("/v0/user/{id}/avatar", TestService.USER_USER_ID)
                .retrieve().toBodilessEntity();
        assertNull(userRepository.findById(TestService.USER_USER_ID).orElseThrow().getAvatar());
    }

    /*
        Chats
     */

    @Test
    void userChatsInVisibleChannels() {
        user.get()
                .uri("/v0/chat/{id}/messages?page=0&size=10", TestService.CHAT_LOBBY_ID)
                .retrieve().toBodilessEntity();
        user.post()
                .uri("/v0/chat/{id}/message", TestService.CHAT_LOBBY_ID)
                .body(markdown("hello"))
                .retrieve().toBodilessEntity();
    }

    @Test
    void hiddenChannelCannotBeReadOrWritten() {
        assertForbidden(() -> user.get()
                .uri("/v0/chat/{id}/messages?page=0&size=10", TestService.CHAT_TEAM_ID)
                .retrieve().toBodilessEntity());
        assertForbidden(() -> user.post()
                .uri("/v0/chat/{id}/message", TestService.CHAT_TEAM_ID)
                .body(markdown("let me in"))
                .retrieve().toBodilessEntity());
    }

    @Test
    void modsSeeTheHiddenChannel() {
        testService.addGroup(testService.userUser(), testService.groupMod());

        user.get()
                .uri("/v0/chat/{id}/messages?page=0&size=10", TestService.CHAT_TEAM_ID)
                .retrieve().toBodilessEntity();
    }

    @Test
    void onlyModsDeleteMessagesOfOthers() {
        var message = adminMessage();

        assertForbidden(() -> user.delete()
                .uri("/v0/chat/{id}/message/{messageId}", TestService.CHAT_LOBBY_ID, message.getId())
                .retrieve().toBodilessEntity());

        testService.addGroup(testService.userUser(), testService.groupMod());
        user.delete()
                .uri("/v0/chat/{id}/message/{messageId}", TestService.CHAT_LOBBY_ID, message.getId())
                .retrieve().toBodilessEntity();
        assertTrue(chatService.messageById(message.getId()).isEmpty());
    }

    @Test
    void userDeletesTheirOwnMessage() {
        var message = chatService.createMessage(chatService.chatById(TestService.CHAT_LOBBY_ID).orElseThrow(),
                testService.userUser(), markdown("mine"));

        user.delete()
                .uri("/v0/chat/{id}/message/{messageId}", TestService.CHAT_LOBBY_ID, message.getId())
                .retrieve().toBodilessEntity();
        assertTrue(chatService.messageById(message.getId()).isEmpty());
    }

    @Test
    void bannedUserIsDenied() {
        var banned = testService.userUser();
        banned.setBan(TestService.ban("test"));
        userRepository.save(banned);

        assertForbidden(() -> user.get()
                .uri("/v0/chat/{id}/messages?page=0&size=10", TestService.CHAT_LOBBY_ID)
                .retrieve().toBodilessEntity());
    }

    private Message adminMessage() {
        var chat = chatService.chatById(TestService.CHAT_LOBBY_ID).orElseThrow();
        return chatService.createMessage(chat, testService.userAdmin(), markdown("from admin"));
    }

    private static MessageCreationDTO markdown(String text) {
        var content = new MarkdownMessageContentDTO();
        content.setText(text);
        var message = new MessageCreationDTO();
        message.setContent(List.of(content));
        return message;
    }

    private static LinkedMultiValueMap<String, Object> avatar() {
        var parts = new LinkedMultiValueMap<String, Object>();
        parts.add("file", new ByteArrayResource("fake-avatar-data".getBytes()) {
            @Override
            public String getFilename() {
                return "avatar.png";
            }
        });
        return parts;
    }

    private RestClient client(User user) {
        return RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultHeader("Authorization", testService.bearerToken(user))
                .build();
    }

    private static void assertForbidden(Executable executable) {
        var exception = assertThrows(HttpClientErrorException.class, executable);
        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
    }
}
