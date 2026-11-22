package de.marcschuler.onyxserver.service;

import de.marcschuler.onyxserver.OnyxTest;
import de.marcschuler.onyxserver.TestService;
import de.marcschuler.onyxserver.dto.SectionCreateDTO;
import de.marcschuler.onyxserver.dto.data.ChannelDTO;
import de.marcschuler.onyxserver.dto.data.SectionDTO;
import de.marcschuler.onyxserver.service.websocket.WebSocketConnectionService;
import de.marcschuler.onyxserver.webclient.ClientVisibleServerState;
import de.marcschuler.onyxserver.webclient.WebClient;
import de.marcschuler.onyxserver.webclient.messages.MessageBody;
import de.marcschuler.onyxserver.webclient.messages.section.SectionChangeEvent;
import de.marcschuler.onyxserver.webclient.messages.section.SectionMoveEvent;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@OnyxTest
@Transactional
class SectionServiceTest {

    @Autowired
    private SectionService sectionService;

    @Autowired
    private TestService testService;

    @MockitoBean
    private WebSocketConnectionService webSocketConnectionService;

    @Test
    void testFindById() {
        var section = testService.sectionLobby();
        var found = sectionService.findById(section.getId());

        assertTrue(found.isPresent());
        assertEquals(section.getId(), found.get().getId());
    }

    @Test
    void testFindByIdNotFound() {
        var found = sectionService.findById(UUID.randomUUID());
        assertTrue(found.isEmpty());
    }

    @Test
    void testCreate() {
        var server = testService.sectionLobby().getServer();
        var initialSize = server.getSections().size();

        var section = sectionService.create(server, new SectionCreateDTO("New Section"));

        assertEquals("New Section", section.getName());
        assertEquals(initialSize + 1, server.getSections().size());
        assertTrue(server.getSections().stream().anyMatch(s -> "New Section".equals(s.getName())));
        verify(webSocketConnectionService).serverStateChanged(null);
    }

    @Test
    void testDelete() {
        var section = testService.sectionTalk();
        var server = section.getServer();

        sectionService.delete(section);

        assertFalse(server.getSections().contains(section));
        verify(webSocketConnectionService).serverStateChanged(null);
    }

    @Test
    void testOrder() {
        var server = testService.sectionLobby().getServer();
        var section = server.getSections().getFirst();

        sectionService.order(section, 1);

        assertEquals(1, server.getSections().indexOf(section));
        // a client that only sees this section gets the order among its visible sections
        var event = sentToClientsSeeingSection(section.getId()).apply(client(state(section.getId(), List.of())));
        assertEquals(new SectionMoveEvent(section.getId(), 0), event);
    }

    @Test
    void testUpdate() {
        var section = testService.sectionLobby();
        var dto = new SectionDTO();
        dto.setName("Renamed Section");

        sectionService.update(section, dto);

        assertEquals("Renamed Section", section.getName());
        var event = sentToClientsSeeingSection(section.getId());
        // the channels of the section are only sent if the client sees them
        var sees = assertInstanceOf(SectionChangeEvent.class,
                event.apply(client(state(section.getId(), List.of(TestService.CHANNEL_LOBBY_ID)))));
        assertEquals("Renamed Section", sees.channel().getName());
        assertEquals(List.of(TestService.CHANNEL_LOBBY_ID), sees.channel().getChannels().stream().map(ChannelDTO::getId).toList());
        var hidden = assertInstanceOf(SectionChangeEvent.class, event.apply(client(state(section.getId(), List.of()))));
        assertEquals(List.of(), hidden.channel().getChannels());
    }

    @Test
    void testGet() {
        var section = testService.sectionLobby();
        var found = sectionService.get(section.getId());

        assertTrue(found.isPresent());
        assertEquals(section.getId(), found.get().getId());
    }
    /**
     * The event the service sent to the clients that see the section, built per client
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private Function<WebClient, MessageBody> sentToClientsSeeingSection(UUID sectionId) {
        ArgumentCaptor<Function<WebClient, MessageBody>> captor = ArgumentCaptor.forClass((Class) Function.class);
        verify(webSocketConnectionService).sendToClientsSeeingSection(eq(sectionId), captor.capture());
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
