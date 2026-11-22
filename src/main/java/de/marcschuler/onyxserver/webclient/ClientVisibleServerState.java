package de.marcschuler.onyxserver.webclient;

import lombok.Data;
import org.jspecify.annotations.Nullable;

import java.util.*;

/**
 * A client sometimes cannot see every section and channel
 * This is a list of every section and channel the client can see
 * Also a list where the client thinks every user is in (null for no channel)
 * This list may update when sections/channels get added or deleted,
 * user join or leave a channel/the server, the users group change
 * or the PermissionOverwrites change
 */
@Data
public class ClientVisibleServerState {
    /**
     * The visible sections with their visible channels, both in the order of the server
     */
    private Map<UUID, List<UUID>> sections = new LinkedHashMap<>();
    /**
     * Every connected user and the channel it is in, null for no (or an invisible) channel
     */
    private Map<String, UUID> usersInChannels = new HashMap<>();
    /**
     * The visible channels whose chat the client can read (CHANNEL_CHAT_READ).
     * Only decides who gets chat events, the client is not told about changes
     */
    private Set<UUID> readableChannels = new HashSet<>();

    public boolean seesSection(UUID sectionId) {
        return sections.containsKey(sectionId);
    }

    public boolean seesChannel(UUID channelId) {
        return sectionOf(channelId) != null;
    }

    public boolean readsChannel(UUID channelId) {
        return readableChannels.contains(channelId);
    }

    /**
     * @return the visible section the channel is in, null if the channel is invisible
     */
    public @Nullable UUID sectionOf(UUID channelId) {
        for (var section : sections.entrySet())
            if (section.getValue().contains(channelId))
                return section.getKey();
        return null;
    }

    /**
     * @return the position of the channel among the visible channels of its section, -1 if it is invisible
     */
    public int channelOrder(UUID channelId) {
        var sectionId = sectionOf(channelId);
        return sectionId != null ? sections.get(sectionId).indexOf(channelId) : -1;
    }

    /**
     * @return the position of the section among the visible sections, -1 if it is invisible
     */
    public int sectionOrder(UUID sectionId) {
        return List.copyOf(sections.keySet()).indexOf(sectionId);
    }
}
