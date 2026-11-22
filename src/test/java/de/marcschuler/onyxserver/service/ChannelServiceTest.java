package de.marcschuler.onyxserver.service;

import de.marcschuler.onyxserver.OnyxTest;
import de.marcschuler.onyxserver.TestService;
import de.marcschuler.onyxserver.dto.data.ChannelDTO;
import de.marcschuler.onyxserver.service.websocket.WebSocketConnectionService;
import de.marcschuler.onyxserver.webclient.ClientVisibleServerState;
import de.marcschuler.onyxserver.webclient.WebClient;
import de.marcschuler.onyxserver.webclient.messages.MessageBody;
import de.marcschuler.onyxserver.webclient.messages.channel.ChannelChangeEvent;
import de.marcschuler.onyxserver.webclient.messages.channel.ChannelMoveEvent;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@OnyxTest
@Transactional
class ChannelServiceTest {

    @Autowired
    private ChannelService channelService;

    @Autowired
    private TestService testService;

    @MockitoBean
    private WebSocketConnectionService webSocketConnectionService;

    @Test
    void testCreate() {
        var section = testService.sectionTalk();
        var initialSize = section.getChannels().size();

        var channel = channelService.create("New Channel", section);

        assertNotNull(channel.getId());
        assertEquals("New Channel", channel.getName());
        assertEquals(initialSize + 1, section.getChannels().size());
        verify(webSocketConnectionService).serverStateChanged(null);
    }

    @Test
    void testGet() {
        var channel = testService.channelLobby();
        var found = channelService.get(channel.getId());

        assertTrue(found.isPresent());
        assertEquals(channel.getId(), found.get().getId());
    }

    @Test
    void testGetNotFound() {
        var found = channelService.get(java.util.UUID.randomUUID());
        assertTrue(found.isEmpty());
    }

    @Test
    void testOrder() {
        var section = testService.sectionTalk();
        var channel = section.getChannels().getFirst();

        channelService.order(channel, 1);

        assertEquals(1, section.getChannels().indexOf(channel));
        // a client that only sees this channel gets the order among its visible channels
        var event = (ChannelMoveEvent) sentToClientsSeeingChannel(channel.getId())
                .apply(client(state(section.getId(), List.of(channel.getId()))));
        assertEquals(new ChannelMoveEvent(channel.getId(), 0, null), event);
    }

    @Test
    void testMoveToOtherSection() {
        var talkSection = testService.sectionTalk();
        var lobbySection = testService.sectionLobby();
        var channel = talkSection.getChannels().getFirst();
        // sees the channel before and after the move: gets a move with its own order
        var stillSees = client(state(lobbySection.getId(), List.of(TestService.CHANNEL_LOBBY_ID, channel.getId())));
        // doesn't see it after the move: the state update sends a delete, no move
        var lostIt = client(state(lobbySection.getId(), List.of(TestService.CHANNEL_LOBBY_ID)));
        when(webSocketConnectionService.clientsSeeingChannel(channel.getId())).thenReturn(List.of(stillSees, lostIt));

        channelService.move(channel, lobbySection, 0);

        assertFalse(talkSection.getChannels().contains(channel));
        assertTrue(lobbySection.getChannels().contains(channel));
        verify(stillSees).send(new ChannelMoveEvent(channel.getId(), 1, lobbySection.getId()));
        verify(lostIt, never()).send(any());
    }

    @Test
    void testMoveToSameSectionDoesNothing() {
        var section = testService.sectionTalk();
        var channel = section.getChannels().getFirst();

        channelService.move(channel, section, 0);

        assertTrue(section.getChannels().contains(channel));
        verify(webSocketConnectionService, never()).clientsSeeingChannel(any());
    }

    @Test
    void testEdit() {
        var channel = testService.channelLobby();
        var dto = new ChannelDTO();
        dto.setName("Renamed Lobby");

        channelService.edit(channel, dto);

        assertEquals("Renamed Lobby", channel.getName());
        var event = sentToClientsSeeingChannel(channel.getId()).apply(mock(WebClient.class));
        assertEquals("Renamed Lobby", assertInstanceOf(ChannelChangeEvent.class, event).channel().getName());
    }

    @Test
    void testDelete() {
        var channel = testService.channelLobby();
        var section = channel.getSection();

        channelService.delete(channel);

        assertFalse(section.getChannels().contains(channel));
        verify(webSocketConnectionService).serverStateChanged(null);
    }
    /**
     * The event the service sent to the clients that see the channel, built per client
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private Function<WebClient, MessageBody> sentToClientsSeeingChannel(UUID channelId) {
        ArgumentCaptor<Function<WebClient, MessageBody>> captor = ArgumentCaptor.forClass((Class) Function.class);
        verify(webSocketConnectionService).sendToClientsSeeingChannel(eq(channelId), captor.capture());
        return captor.getValue();
    }

    private static WebClient client(ClientVisibleServerState state) {
        var client = mock(WebClient.class);
        when(client.getServerState()).thenReturn(state);
        return client;
    }

    private static ClientVisibleServerState state(UUID sectionId, List<UUID> channelIds) {
        var state = new ClientVisibleServerState();
        state.getSections().put(sectionId, channelIds);
        return state;
    }
}
