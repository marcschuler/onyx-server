package de.marcschuler.onyxserver.service.websocket;

import de.marcschuler.onyxserver.service.AuthService;
import de.marcschuler.onyxserver.webclient.ClientVisibleServerState;
import de.marcschuler.onyxserver.webclient.WebClient;
import de.marcschuler.onyxserver.webclient.WebClientState;
import de.marcschuler.onyxserver.webclient.messages.MessageBody;
import de.marcschuler.onyxserver.webclient.messages.channel.ChannelMoveEvent;
import de.marcschuler.onyxserver.webclient.messages.section.SectionMoveEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * The sending only to clients that see or read something, see {@link ClientVisibleServerState}
 */
class WebSocketConnectionServiceSendTest {

    private final UUID sectionA = UUID.randomUUID();
    private final UUID sectionB = UUID.randomUUID();
    private final UUID channel1 = UUID.randomUUID();
    private final UUID channel2 = UUID.randomUUID();

    private WebSocketConnectionService service;

    @BeforeEach
    void setUp() {
        service = new WebSocketConnectionService(mock(ApplicationEventPublisher.class), mock(AuthService.class), mock(ObjectMapper.class));
    }

    @Test
    void chatEventsOnlyReachReaders() {
        var reader = client(WebClientState.LOGGED_IN, state(Set.of(channel1)));
        var onlyViewer = client(WebClientState.LOGGED_IN, state(Set.of()));
        var disconnected = client(WebClientState.INVALID, state(Set.of(channel1)));
        var withoutState = client(WebClientState.LOGGED_IN, null);
        var event = mock(MessageBody.class);

        service.sendToClientsReading(channel1, event);

        verify(reader).send(event);
        verify(onlyViewer, never()).send(any());
        verify(disconnected, never()).send(any());
        verify(withoutState, never()).send(any());
    }

    @Test
    void channelEventsOnlyReachViewersWithTheirOwnOrder() {
        var seesBoth = client(WebClientState.LOGGED_IN, state(Set.of()));
        var seesOnlyChannel2 = client(WebClientState.LOGGED_IN, state(Set.of()));
        seesOnlyChannel2.getServerState().getSections().put(sectionA, List.of(channel2));
        var seesNothing = client(WebClientState.LOGGED_IN, state(Set.of()));
        seesNothing.getServerState().getSections().clear();

        service.sendToClientsSeeingChannel(channel2, client ->
                new ChannelMoveEvent(channel2, client.getServerState().channelOrder(channel2), null));

        verify(seesBoth).send(new ChannelMoveEvent(channel2, 1, null));
        verify(seesOnlyChannel2).send(new ChannelMoveEvent(channel2, 0, null));
        verify(seesNothing, never()).send(any());
        assertEquals(List.of(seesBoth, seesOnlyChannel2), service.clientsSeeingChannel(channel2));
    }

    @Test
    void sectionEventsOnlyReachViewersWithTheirOwnOrder() {
        var seesBoth = client(WebClientState.LOGGED_IN, state(Set.of()));
        var seesOnlyB = client(WebClientState.LOGGED_IN, state(Set.of()));
        seesOnlyB.getServerState().getSections().remove(sectionA);
        var seesOnlyA = client(WebClientState.LOGGED_IN, state(Set.of()));
        seesOnlyA.getServerState().getSections().remove(sectionB);

        service.sendToClientsSeeingSection(sectionB, client ->
                new SectionMoveEvent(sectionB, client.getServerState().sectionOrder(sectionB)));

        verify(seesBoth).send(new SectionMoveEvent(sectionB, 1));
        verify(seesOnlyB).send(new SectionMoveEvent(sectionB, 0));
        verify(seesOnlyA, never()).send(any());
    }

    /**
     * A state with section A (channel 1 and 2) and an empty section B
     */
    private ClientVisibleServerState state(Set<UUID> readableChannels) {
        var sections = new LinkedHashMap<UUID, List<UUID>>();
        sections.put(sectionA, List.of(channel1, channel2));
        sections.put(sectionB, List.of());
        var state = new ClientVisibleServerState();
        state.setSections(sections);
        state.setReadableChannels(readableChannels);
        return state;
    }

    private WebClient client(WebClientState clientState, ClientVisibleServerState serverState) {
        var client = mock(WebClient.class);
        when(client.getState()).thenReturn(clientState);
        when(client.getServerState()).thenReturn(serverState);
        service.clients().add(client);
        return client;
    }
}
