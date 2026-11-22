package de.marcschuler.onyxserver.service.websocket;

import de.marcschuler.onyxserver.service.websocket.WebSocketService.UserMove;
import de.marcschuler.onyxserver.webclient.ClientVisibleServerState;
import org.junit.jupiter.api.Test;

import java.util.*;

import static de.marcschuler.onyxserver.service.websocket.WebSocketService.compareClientVisibleState;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebSocketServiceCompareStateTest {

    private final UUID sectionA = UUID.randomUUID();
    private final UUID sectionB = UUID.randomUUID();
    private final UUID channel1 = UUID.randomUUID();
    private final UUID channel2 = UUID.randomUUID();
    private final UUID channel3 = UUID.randomUUID();

    @Test
    void sameStateHasNoChange() {
        var state = state(Map.of(sectionA, List.of(channel1)), users("u1", channel1));

        var change = compareClientVisibleState(state, state(Map.of(sectionA, List.of(channel1)), users("u1", channel1)));

        assertTrue(change.isEmpty());
    }

    @Test
    void withoutOldStateEverythingIsAddedInOrder() {
        var sections = new LinkedHashMap<UUID, List<UUID>>();
        sections.put(sectionB, List.of(channel3, channel2));
        sections.put(sectionA, List.of(channel1));

        var change = compareClientVisibleState(null, state(sections, users("u1", channel1)));

        assertEquals(List.of(sectionB, sectionA), change.sectionAdded());
        assertEquals(List.of(channel3, channel2, channel1), change.channelAdded());
        assertEquals(List.of(), change.sectionRemoved());
        assertEquals(List.of(), change.channelRemoved());
        // without an old state the user counts as in no channel before
        assertEquals(List.of(new UserMove("u1", null, channel1)), change.movedUsers());
    }

    @Test
    void sectionAndChannelsBecomeVisibleAndInvisible() {
        var before = state(Map.of(sectionA, List.of(channel1)), users());
        var after = state(Map.of(sectionB, List.of(channel2, channel3)), users());

        var change = compareClientVisibleState(before, after);

        assertEquals(List.of(sectionB), change.sectionAdded());
        assertEquals(List.of(sectionA), change.sectionRemoved());
        assertEquals(List.of(channel2, channel3), change.channelAdded());
        assertEquals(List.of(channel1), change.channelRemoved());
    }

    @Test
    void channelMovedBetweenVisibleSectionsIsNoChange() {
        var before = new LinkedHashMap<UUID, List<UUID>>();
        before.put(sectionA, List.of(channel1, channel2));
        before.put(sectionB, List.of());
        var after = new LinkedHashMap<UUID, List<UUID>>();
        after.put(sectionA, List.of(channel1));
        after.put(sectionB, List.of(channel2));

        assertTrue(compareClientVisibleState(state(before, users()), state(after, users())).isEmpty());
    }

    @Test
    void usersMoveIncludingIntoAndOutOfInvisibleChannels() {
        var sections = Map.of(sectionA, List.of(channel1, channel2));
        var before = users("switches", channel1, "joins", null, "hidden", channel2, "stays", channel1, "leaves", channel1);
        var after = users("switches", channel2, "joins", channel1, "hidden", null, "stays", channel1);

        var moves = compareClientVisibleState(state(sections, before), state(sections, after)).movedUsers();

        // "leaves" left the server: that has its own events, it is no move
        assertEquals(3, moves.size());
        assertTrue(moves.contains(new UserMove("switches", channel1, channel2)));
        assertTrue(moves.contains(new UserMove("joins", null, channel1)));
        assertTrue(moves.contains(new UserMove("hidden", channel2, null)));
    }

    @Test
    void userConnectedAndJoinedSinceTheOldStateMovesIntoTheChannel() {
        var sections = Map.of(sectionA, List.of(channel1));
        var before = users("old", null);
        var after = users("old", null, "connectedInChannel", channel1, "connectedInNoChannel", null);

        var moves = compareClientVisibleState(state(sections, before), state(sections, after)).movedUsers();

        assertEquals(List.of(new UserMove("connectedInChannel", null, channel1)), moves);
    }

    private static ClientVisibleServerState state(Map<UUID, List<UUID>> sections, Map<String, UUID> users) {
        var state = new ClientVisibleServerState();
        state.setSections(sections);
        state.setUsersInChannels(users);
        return state;
    }

    /**
     * pairs of user id and channel, the channel may be null
     */
    private static Map<String, UUID> users(Object... pairs) {
        var users = new HashMap<String, UUID>();
        for (int i = 0; i < pairs.length; i += 2)
            users.put((String) pairs[i], (UUID) pairs[i + 1]);
        return users;
    }
}
