package de.marcschuler.onyxserver.controller.v0;

import de.marcschuler.onyxserver.OnyxTest;
import de.marcschuler.onyxserver.TestService;
import de.marcschuler.onyxserver.data.Channel;
import de.marcschuler.onyxserver.dto.data.MessageDTO;
import de.marcschuler.onyxserver.dto.data.message.MarkdownMessageContentDTO;
import de.marcschuler.onyxserver.dto.data.message.MessageCreationDTO;
import de.marcschuler.onyxserver.dto.data.message.MessageReactionDTO;
import de.marcschuler.onyxserver.repository.ChannelRepository;
import de.marcschuler.onyxserver.service.ChannelService;
import de.marcschuler.onyxserver.service.websocket.WebSocketConnectionService;
import de.marcschuler.onyxserver.webclient.messages.chat.ChatMessageEvent;
import de.marcschuler.onyxserver.webclient.messages.chat.MessageReactionAddEvent;
import de.marcschuler.onyxserver.webclient.messages.chat.MessageReactionRemoveEvent;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@OnyxTest
@Slf4j
class ChatControllerTest {

    @LocalServerPort
    private int port;

    @Autowired
    private TestService testService;

    @Autowired
    private ChannelService channelService;

    @Autowired
    private ChannelRepository channelRepository;

    @MockitoBean
    private WebSocketConnectionService webSocketConnectionService;

    private RestClient restClient;

    @BeforeEach
    void setUp() {
        restClient = RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultHeader("Authorization", testService.bearerToken(testService.userAdmin()))
                .build();
    }

    @Test
    void testMessages() {
        var messages = restClient.get()
                .uri("/v0/chat/{id}/messages?page=0&size=10", TestService.CHAT_LOBBY_ID)
                .retrieve()
                .body(String.class);
        assertNotNull(messages);
    }

    @Test
    void testMessagesLatest() {
        var messages = restClient.get()
                .uri("/v0/chat/{id}/messages/latest?size=10", TestService.CHAT_LOBBY_ID)
                .retrieve()
                .body(String.class);
        assertNotNull(messages);
    }

    @Test
    void testSendMessage() {
        var markdown = new MarkdownMessageContentDTO();
        markdown.setText("Hello from test!");

        var creationDTO = new MessageCreationDTO();
        creationDTO.setContent(List.of(markdown));

        var message = restClient.post()
                .uri("/v0/chat/{id}/message", TestService.CHAT_LOBBY_ID)
                .body(creationDTO)
                .retrieve()
                .body(String.class);
        assertNotNull(message);

        // only to the clients that can read the chat of the channel
        verify(webSocketConnectionService).sendToClientsReading(eq(TestService.CHANNEL_LOBBY_ID), isA(ChatMessageEvent.class));
    }

    @Test
    void testSendMessageChatModeNone() {
        var markdown = new MarkdownMessageContentDTO();
        markdown.setText("Hello from none test!");

        var creationDTO = new MessageCreationDTO();
        creationDTO.setContent(List.of(markdown));

        assertThrows(HttpClientErrorException.Forbidden.class, () ->
                restClient.post()
                        .uri("/v0/chat/{id}/message", TestService.CHAT_TALKING_I_ID)
                        .body(creationDTO)
                        .retrieve()
                        .body(String.class)
        );

        verify(webSocketConnectionService, never()).sendToClientsReading(any(), any());
    }

    @Test
    void testSendMessageChatModeTemporary() {
        var section = testService.sectionTalk();
        var channel = channelService.create("temp-channel", section);
        channel.setChatMode(Channel.ChatMode.TEMPORARY);
        channel = channelRepository.save(channel);

        var markdown = new MarkdownMessageContentDTO();
        markdown.setText("Hello from temporary test!");

        var creationDTO = new MessageCreationDTO();
        creationDTO.setContent(List.of(markdown));

        var message = restClient.post()
                .uri("/v0/chat/{id}/message", channel.getChat().getId())
                .body(creationDTO)
                .retrieve()
                .body(MessageDTO.class);
        assertNotNull(message);
        assertNotNull(message.getId());

        verify(webSocketConnectionService).sendToClientsReading(eq(channel.getId()), isA(ChatMessageEvent.class));

        assertFalse(containsMessage(channel.getChat().getId(), message.getId()));
    }

    @Test
    void testDeleteMessage() {
        var markdown = new MarkdownMessageContentDTO();
        markdown.setText("Hello from delete test!");

        var creationDTO = new MessageCreationDTO();
        creationDTO.setContent(List.of(markdown));

        var created = restClient.post()
                .uri("/v0/chat/{id}/message", TestService.CHAT_LOBBY_ID)
                .body(creationDTO)
                .retrieve()
                .body(MessageDTO.class);
        assertNotNull(created);
        assertNotNull(created.getId());

        assertTrue(containsMessage(created.getId()));

        restClient.delete()
                .uri("/v0/chat/{id}/message/{messageId}", TestService.CHAT_LOBBY_ID, created.getId())
                .retrieve()
                .toBodilessEntity();

        assertFalse(containsMessage(created.getId()));
    }

    @Test
    void testAddAndRemoveReaction() {
        var message = sendMessage("react to me");

        var reaction = addReaction(message.getId(), "👍");
        assertNotNull(reaction);
        assertNotNull(reaction.getId());
        assertEquals("👍", reaction.getEmoji());
        verify(webSocketConnectionService).sendToClientsReading(eq(TestService.CHANNEL_LOBBY_ID), isA(MessageReactionAddEvent.class));

        // reacting twice with the same emoji keeps the first reaction
        var again = addReaction(message.getId(), "👍");
        assertNotNull(again);
        assertEquals(reaction.getId(), again.getId());

        restClient.delete()
                .uri("/v0/chat/{id}/message/{messageId}/reaction?emoji={emoji}", TestService.CHAT_LOBBY_ID, message.getId(), "👍")
                .retrieve()
                .toBodilessEntity();
        verify(webSocketConnectionService).sendToClientsReading(eq(TestService.CHANNEL_LOBBY_ID), isA(MessageReactionRemoveEvent.class));
    }

    @Test
    void testReactionMustBeAllowedOnTheServer() {
        var message = sendMessage("react to me");

        var ex = assertThrows(HttpClientErrorException.class, () -> addReaction(message.getId(), "🦄"));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    void testReactionNeedsReactPermission() {
        var message = sendMessage("react to me");
        var user = RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultHeader("Authorization", testService.bearerToken(testService.userUser()))
                .build();

        var reaction = user.put()
                .uri("/v0/chat/{id}/message/{messageId}/reaction?emoji={emoji}", TestService.CHAT_LOBBY_ID, message.getId(), "❤️")
                .retrieve()
                .body(MessageReactionDTO.class);
        assertNotNull(reaction);

        var team = sendMessage(TestService.CHAT_TEAM_ID, "for the team");
        var ex = assertThrows(HttpClientErrorException.class, () -> user.put()
                .uri("/v0/chat/{id}/message/{messageId}/reaction?emoji={emoji}", TestService.CHAT_TEAM_ID, team.getId(), "❤️")
                .retrieve()
                .toBodilessEntity());
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void testReactionOnMessageOfOtherChat() {
        var message = sendMessage("react to me");

        // like other unknown ids this is no 404 yet, so only check that it is rejected
        assertThrows(RestClientResponseException.class, () -> restClient.put()
                .uri("/v0/chat/{id}/message/{messageId}/reaction?emoji={emoji}", TestService.CHAT_TEAM_ID, message.getId(), "👍")
                .retrieve()
                .toBodilessEntity());

        var stored = findMessage(TestService.CHAT_LOBBY_ID, message.getId());
        assertEquals(0, stored.get("reactions").size());
    }

    private MessageReactionDTO addReaction(UUID messageId, String emoji) {
        return restClient.put()
                .uri("/v0/chat/{id}/message/{messageId}/reaction?emoji={emoji}", TestService.CHAT_LOBBY_ID, messageId, emoji)
                .retrieve()
                .body(MessageReactionDTO.class);
    }

    private MessageDTO sendMessage(String text) {
        return sendMessage(TestService.CHAT_LOBBY_ID, text);
    }

    private MessageDTO sendMessage(UUID chatId, String text) {
        var markdown = new MarkdownMessageContentDTO();
        markdown.setText(text);
        var creationDTO = new MessageCreationDTO();
        creationDTO.setContent(List.of(markdown));
        var message = restClient.post()
                .uri("/v0/chat/{id}/message", chatId)
                .body(creationDTO)
                .retrieve()
                .body(MessageDTO.class);
        assertNotNull(message);
        return message;
    }

    private JsonNode findMessage(UUID chatId, UUID messageId) {
        var messages = restClient.get()
                .uri("/v0/chat/{id}/messages?page=0&size=100", chatId)
                .retrieve()
                .body(JsonNode.class);
        assertNotNull(messages);
        for (JsonNode message : messages.get("content"))
            if (messageId.toString().equals(message.get("id").asText()))
                return message;
        return fail("message " + messageId + " not found");
    }

    private boolean containsMessage(UUID messageId) {
        return containsMessage(TestService.CHAT_LOBBY_ID, messageId);
    }

    private boolean containsMessage(UUID chatId, UUID messageId) {
        var messages = restClient.get()
                .uri("/v0/chat/{id}/messages?page=0&size=100", chatId)
                .retrieve()
                .body(JsonNode.class);
        if (messages == null || !messages.has("content")) {
            return false;
        }
        for (JsonNode message : messages.get("content")) {
            if (messageId.toString().equals(message.get("id").asText())) {
                return true;
            }
        }
        return false;
    }
}
