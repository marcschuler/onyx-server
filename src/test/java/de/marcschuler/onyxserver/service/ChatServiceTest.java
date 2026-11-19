package de.marcschuler.onyxserver.service;

import de.marcschuler.onyxserver.OnyxTest;
import de.marcschuler.onyxserver.TestService;
import de.marcschuler.onyxserver.data.Channel;
import de.marcschuler.onyxserver.data.file.File;
import de.marcschuler.onyxserver.data.file.FileScope;
import de.marcschuler.onyxserver.data.message.FileMessageContent;
import de.marcschuler.onyxserver.data.message.MarkdownMessageContent;
import de.marcschuler.onyxserver.dto.data.FileDTO;
import de.marcschuler.onyxserver.dto.data.HashDTO;
import de.marcschuler.onyxserver.dto.data.message.FileMessageContentDTO;
import de.marcschuler.onyxserver.dto.data.message.MarkdownMessageContentDTO;
import de.marcschuler.onyxserver.dto.data.message.MessageContentDTO;
import de.marcschuler.onyxserver.dto.data.message.MessageCreationDTO;
import de.marcschuler.onyxserver.error.InvalidMessageException;
import de.marcschuler.onyxserver.repository.ChannelRepository;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@OnyxTest
@Slf4j
class ChatServiceTest {

    @Autowired
    private ChatService chatService;

    @Autowired
    private TestService testService;

    @Autowired
    private StorageService storageService;

    @Autowired
    private FileService fileService;

    @Autowired
    private ChannelRepository channelRepository;

    private static final UUID CHANNEL_OTHER_ID = UUID.fromString("b767a8d8-698c-4fa6-b48e-c2fba37a7225");

    private static final class NotExistingMessageContentDTO extends MessageContentDTO {
    }

    @Test
    void testCreateInvalidMessageType() {
        var dto = new NotExistingMessageContentDTO();
        var user = testService.userAdmin();
        assertThrows(IllegalStateException.class, () -> chatService.createMessageContent(dto, user, FileScope.SERVER, null));
    }

    @Test
    void createMessage() throws Exception {
        var chat = testService.channelLobby().getChat();
        var user = testService.userAdmin();

        var multipartFile = new MockMultipartFile(
                "file", "test.txt", "text/plain",
                new ByteArrayInputStream("Hello, World!".getBytes()));
        var file = fileService.uploadFile(multipartFile, user);

        var markdownContent = new MarkdownMessageContentDTO();
        markdownContent.setText("Hello **World**!");

        var creationDto = new MessageCreationDTO();
        creationDto.setContent(List.of(markdownContent, fileContent(file)));

        var message = chatService.createMessage(chat, user, creationDto);
        assertNotNull(message.getId());
        assertEquals(2, message.getContent().size());

        var markdownPart = (MarkdownMessageContent) message.getContent().get(0);
        assertEquals("Hello **World**!", markdownPart.getText());

        var filePart = (FileMessageContent) message.getContent().get(1);
        assertEquals(file.getId(), filePart.getFile().getId());

        var attached = fileService.get(file.getId()).orElseThrow();
        assertEquals(FileScope.CHAT, attached.getScope(), "file is attached to the chat");
        assertEquals(chat.getId(), attached.getChat().getId());
    }

    @Test
    void createMessageWithFileOfOtherUserFails() throws Exception {
        var chat = testService.channelLobby().getChat();
        var file = fileService.uploadFile(new MockMultipartFile(
                "file", "foreign.txt", "text/plain", "not yours".getBytes()), testService.userUser());

        var creationDto = new MessageCreationDTO();
        creationDto.setContent(List.of(fileContent(file)));

        var admin = testService.userAdmin();
        assertThrows(InvalidMessageException.class, () -> chatService.createMessage(chat, admin, creationDto));
        assertEquals(FileScope.UNATTACHED, fileService.get(file.getId()).orElseThrow().getScope());
    }

    @Test
    void rejectedMessageDoesNotAttachFile() throws Exception {
        var chat = testService.channelLobby().getChat();
        var user = testService.userAdmin();
        var file = fileService.uploadFile(new MockMultipartFile(
                "file", "retry.txt", "text/plain", "send me again".getBytes()), user);

        var emptyText = new MarkdownMessageContentDTO();
        emptyText.setText("   ");
        var invalid = new MessageCreationDTO();
        invalid.setContent(List.of(fileContent(file), emptyText));
        assertThrows(InvalidMessageException.class, () -> chatService.createMessage(chat, user, invalid));
        assertEquals(FileScope.UNATTACHED, fileService.get(file.getId()).orElseThrow().getScope(),
                "the file is not attached by a rejected message");

        // so the file can still be sent
        var valid = new MessageCreationDTO();
        valid.setContent(List.of(fileContent(file)));
        assertDoesNotThrow(() -> chatService.createMessage(chat, user, valid));
    }

    private static FileMessageContentDTO fileContent(File file) {
        var hashDto = new HashDTO();
        hashDto.setType(file.getHash().getType());
        hashDto.setHash(file.getHash().getHash());

        var fileDto = new FileDTO();
        fileDto.setId(file.getId());
        fileDto.setFilename(file.getFilename());
        fileDto.setContentType(file.getContentType());
        fileDto.setHash(hashDto);
        fileDto.setCreated(file.getCreated());
        fileDto.setSize(file.getSize());

        var fileContent = new FileMessageContentDTO();
        fileContent.setFile(fileDto);
        return fileContent;
    }

    @Test
    @Transactional
    void createMessageWithReply() {
        var chat = testService.channelLobby().getChat();
        var user = testService.userAdmin();

        var firstContent = new MarkdownMessageContentDTO();
        firstContent.setText("First message");
        var firstDto = new MessageCreationDTO();
        firstDto.setContent(List.of(firstContent));
        var firstMessage = chatService.createMessage(chat, user, firstDto);

        var replyContent = new MarkdownMessageContentDTO();
        replyContent.setText("Reply to first");
        var replyDto = new MessageCreationDTO();
        replyDto.setContent(List.of(replyContent));
        replyDto.setRepliesTo(firstMessage.getId());
        var replyMessage = chatService.createMessage(chat, user, replyDto);

        assertNotNull(replyMessage.getRepliesTo());
        assertEquals(firstMessage.getId(), replyMessage.getRepliesTo().getId());
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 10, 50})
    void testChatPagination(int pageSize) {
        var chat = testService.channelLobby().getChat();
        var user = testService.userAdmin();

        long initialCount = chatService.countMessages(chat);
        int newMessages = 51;
        for (int i = 0; i < newMessages; i++) {
            var content = new MarkdownMessageContentDTO();
            content.setText("Message " + i);
            var dto = new MessageCreationDTO();
            dto.setContent(List.of(content));
            chatService.createMessage(chat, user, dto);
        }

        long totalMessages = initialCount + newMessages;
        var page = chatService.page(chat, PageRequest.of(0, pageSize));

        assertEquals(totalMessages, page.getTotalElements());
        assertEquals((int) Math.ceil((double) totalMessages / pageSize), page.getTotalPages());
        assertEquals(pageSize, page.getNumberOfElements());
    }

    @Test
    void createdMessageHasTimeSortedId() {
        var chat = testService.channelLobby().getChat();
        var user = testService.userAdmin();

        var first = chatService.createMessage(chat, user, markdown("first"));
        var second = chatService.createMessage(chat, user, markdown("second"));

        assertEquals(7, first.getId().version(), "UUIDv7");
        assertTrue(first.getId().compareTo(second.getId()) < 0, "ids sort by creation time");
        assertTrue(chatService.messageById(first.getId()).isPresent(), "message is stored with its id");
    }

    @Test
    void createdMessageIsTheStoredOne() {
        var chat = testService.channelLobby().getChat();

        var message = chatService.createMessage(chat, testService.userAdmin(), markdown("stored"));

        // the returned message is mapped and sent to the clients, so its contents need their stored ids
        message.getContent().forEach(content -> assertNotNull(content.getId(), "content id"));
    }

    @Test
    void temporaryMessageIsNotStored() {
        var channel = channelRepository.findById(CHANNEL_OTHER_ID).orElseThrow();
        channel.setChatMode(Channel.ChatMode.TEMPORARY);
        channelRepository.save(channel);
        var count = chatService.countMessages(channel.getChat());

        var message = chatService.createMessage(channel.getChat(), testService.userAdmin(), markdown("gone"));

        assertEquals(7, message.getId().version(), "temporary messages get an id as well");
        assertEquals(count, chatService.countMessages(channel.getChat()));
        assertTrue(chatService.messageById(message.getId()).isEmpty());
    }

    private static MessageCreationDTO markdown(String text) {
        var content = new MarkdownMessageContentDTO();
        content.setText(text);
        var dto = new MessageCreationDTO();
        dto.setContent(List.of(content));
        return dto;
    }
}
