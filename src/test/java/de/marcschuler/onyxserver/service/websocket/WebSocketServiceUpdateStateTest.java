package de.marcschuler.onyxserver.service.websocket;

import de.marcschuler.onyxserver.data.Channel;
import de.marcschuler.onyxserver.data.Section;
import de.marcschuler.onyxserver.data.Server;
import de.marcschuler.onyxserver.dto.data.ChannelDTO;
import de.marcschuler.onyxserver.dto.data.SectionExtendedDTO;
import de.marcschuler.onyxserver.mapper.ServerMapper;
import de.marcschuler.onyxserver.service.ServerService;
import de.marcschuler.onyxserver.webclient.ClientVisibleServerState;
import de.marcschuler.onyxserver.webclient.WebClient;
import de.marcschuler.onyxserver.webclient.messages.MessageBody;
import de.marcschuler.onyxserver.webclient.messages.channel.ChannelCreateEvent;
import de.marcschuler.onyxserver.webclient.messages.channel.ChannelDeleteEvent;
import de.marcschuler.onyxserver.webclient.messages.client.ClientChannelJoinEvent;
import de.marcschuler.onyxserver.webclient.messages.client.ClientChannelLeaveEvent;
import de.marcschuler.onyxserver.webclient.messages.section.SectionCreateEvent;
import de.marcschuler.onyxserver.webclient.messages.section.SectionDeleteEvent;
import de.marcschuler.onyxserver.webclient.messages.server.ServerStateMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class WebSocketServiceUpdateStateTest {

    private final ServerService serverService = mock(ServerService.class);
    private final ServerMapper serverMapper = mock(ServerMapper.class);
    private final WebClient client = mock(WebClient.class);
    private WebSocketService service;

    private final Server server = new Server();
    private final Section general = section("General");
    private final Section team = section("Team");
    private final Channel lobby = channel(general);
    private final Channel gaming = channel(general);
    private final Channel mods = channel(team);

    @BeforeEach
    void setUp() {
        service = spy(new WebSocketService(mock(WebSocketConnectionService.class), serverService, serverMapper,
                null, null, null));
        server.setSections(new ArrayList<>(List.of(general, team)));
        when(serverService.defaultServer()).thenReturn(server);
        when(serverMapper.mapToDTOExtended(any(Section.class))).thenAnswer(invocation -> {
            var dto = new SectionExtendedDTO();
            dto.setId(invocation.<Section>getArgument(0).getId());
            dto.setChannels(new ArrayList<>());
            return dto;
        });
        when(serverMapper.mapToDTO(any(Channel.class))).thenAnswer(invocation -> {
            var dto = new ChannelDTO();
            dto.setId(invocation.<Channel>getArgument(0).getId());
            return dto;
        });
    }

    @Test
    void sectionBecomesVisible_sendsSectionThenChannelsThenUserJoins() {
        var before = state(sections(general, List.of(lobby)), users("mod", null, "user", lobby));
        var after = state(sections(general, List.of(lobby), team, List.of(mods)), users("mod", mods, "user", lobby));

        var sent = update(before, after);

        assertEquals(3, sent.size(), sent.toString());
        assertEquals(team.getId(), assertInstanceOf(SectionCreateEvent.class, sent.get(0)).section().getId());
        assertEquals(1, ((SectionCreateEvent) sent.get(0)).order());
        var channelCreate = assertInstanceOf(ChannelCreateEvent.class, sent.get(1));
        assertEquals(team.getId(), channelCreate.sectionId());
        assertEquals(0, channelCreate.order());
        assertEquals(mods.getId(), channelCreate.channel().getId());
        assertEquals(new ClientChannelJoinEvent("mod", mods.getId()), sent.get(2));
        verify(client).setServerState(after);
    }

    @Test
    void sectionBecomesInvisible_sendsUserLeavesThenChannelsThenSection() {
        var before = state(sections(general, List.of(lobby), team, List.of(mods)), users("mod", mods));
        var after = state(sections(general, List.of(lobby)), users("mod", null));

        var sent = update(before, after);

        assertEquals(List.of(
                new ClientChannelLeaveEvent("mod"),
                new ChannelDeleteEvent(mods.getId()),
                new SectionDeleteEvent(team.getId())), sent);
    }

    @Test
    void addedChannelGetsItsOrderAmongTheVisibleChannels() {
        var before = state(sections(general, List.of(lobby)), users());
        var after = state(sections(general, List.of(lobby, gaming)), users());

        var sent = update(before, after);

        assertEquals(1, sent.size());
        var channelCreate = assertInstanceOf(ChannelCreateEvent.class, sent.getFirst());
        assertEquals(general.getId(), channelCreate.sectionId());
        assertEquals(1, channelCreate.order());
    }

    @Test
    void noChangeSendsNothing() {
        var sent = update(state(sections(general, List.of(lobby)), users("user", lobby)),
                state(sections(general, List.of(lobby)), users("user", lobby)));

        assertEquals(List.of(), sent);
    }

    @Test
    void withoutStateTheWholeServerIsSent() {
        var after = state(sections(general, List.of(lobby)), users());
        var tree = mock(ServerStateMessage.class);
        doReturn(after).when(service).calculateServerStateForClient(client);
        doReturn(tree).when(service).createServerTreeChangeEvent(client);
        when(client.getServerState()).thenReturn(null);

        service.updateClientServerState(client);

        verify(client).setServerState(after);
        verify(client).send(tree);
        verifyNoMoreInteractions(ignoreStubs(client));
    }

    /**
     * Runs an update from one state to the other and returns the sent events, in order
     */
    private List<MessageBody> update(ClientVisibleServerState before, ClientVisibleServerState after) {
        when(client.getServerState()).thenReturn(before);
        doReturn(after).when(service).calculateServerStateForClient(client);

        service.updateClientServerState(client);

        var captor = ArgumentCaptor.forClass(MessageBody.class);
        verify(client, atLeast(0)).send(captor.capture());
        return captor.getAllValues();
    }

    private static Section section(String name) {
        var section = new Section();
        section.setId(UUID.randomUUID());
        section.setName(name);
        return section;
    }

    private static Channel channel(Section section) {
        var channel = new Channel();
        channel.setId(UUID.randomUUID());
        channel.setSection(section);
        section.getChannels().add(channel);
        return channel;
    }

    /**
     * pairs of section and its visible channels, in order
     */
    @SuppressWarnings("unchecked")
    private static Map<UUID, List<UUID>> sections(Object... pairs) {
        var sections = new LinkedHashMap<UUID, List<UUID>>();
        for (int i = 0; i < pairs.length; i += 2)
            sections.put(((Section) pairs[i]).getId(), ((List<Channel>) pairs[i + 1]).stream().map(Channel::getId).toList());
        return sections;
    }

    /**
     * pairs of user id and channel, the channel may be null
     */
    private static Map<String, UUID> users(Object... pairs) {
        var users = new HashMap<String, UUID>();
        for (int i = 0; i < pairs.length; i += 2)
            users.put((String) pairs[i], pairs[i + 1] != null ? ((Channel) pairs[i + 1]).getId() : null);
        return users;
    }

    private static ClientVisibleServerState state(Map<UUID, List<UUID>> sections, Map<String, UUID> users) {
        var state = new ClientVisibleServerState();
        state.setSections(sections);
        state.setUsersInChannels(users);
        return state;
    }
}
