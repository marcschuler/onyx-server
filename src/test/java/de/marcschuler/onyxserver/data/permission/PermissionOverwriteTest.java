package de.marcschuler.onyxserver.data.permission;

import de.marcschuler.onyxserver.data.Channel;
import de.marcschuler.onyxserver.data.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Evaluation order of overwrites: server → section tags → section → channel tags → channel,
 * within each step @everyone → group → user
 */
class PermissionOverwriteTest {

    @Test
    void naturalOrderIsServerTagSectionChannel() {
        var channel = overwrite(PermissionScope.CHANNEL, PermissionSubject.EVERYONE);
        var section = overwrite(PermissionScope.SECTION, PermissionSubject.EVERYONE);
        var tag = overwrite(PermissionScope.TAG, PermissionSubject.EVERYONE);
        var server = overwrite(PermissionScope.SERVER, PermissionSubject.EVERYONE);

        var sorted = new ArrayList<>(List.of(channel, section, tag, server));
        sorted.sort(null);

        assertEquals(List.of(server, tag, section, channel), sorted);
    }

    @Test
    void subjectsAreOrderedWithinAScope() {
        var user = overwrite(PermissionScope.SECTION, PermissionSubject.USER);
        var group = overwrite(PermissionScope.SECTION, PermissionSubject.GROUP);
        var everyone = overwrite(PermissionScope.SECTION, PermissionSubject.EVERYONE);
        var serverUser = overwrite(PermissionScope.SERVER, PermissionSubject.USER);

        var sorted = new ArrayList<>(List.of(user, group, everyone, serverUser));
        sorted.sort(null);

        assertEquals(List.of(serverUser, everyone, group, user), sorted);
    }

    @Test
    void tagOfTheChannelComesAfterTheSection() {
        var channelTag = tag();
        var sectionTag = tag();
        var channel = new Channel();
        channel.getTags().add(channelTag);

        var onChannel = overwrite(PermissionScope.TAG, PermissionSubject.EVERYONE);
        onChannel.getTags().add(channelTag);
        var onSection = overwrite(PermissionScope.TAG, PermissionSubject.EVERYONE);
        onSection.getTags().add(sectionTag);
        var section = overwrite(PermissionScope.SECTION, PermissionSubject.EVERYONE);
        var channelOverwrite = overwrite(PermissionScope.CHANNEL, PermissionSubject.EVERYONE);

        var sorted = new ArrayList<>(List.of(channelOverwrite, onChannel, section, onSection));
        sorted.sort(PermissionOverwrite.evaluationOrder(channel));

        assertEquals(List.of(onSection, section, onChannel, channelOverwrite), sorted);
    }

    @Test
    void sameStepComparesEqual() {
        var a = overwrite(PermissionScope.CHANNEL, PermissionSubject.GROUP);
        var b = overwrite(PermissionScope.CHANNEL, PermissionSubject.GROUP);

        assertEquals(0, a.compareTo(b));
    }

    private static PermissionOverwrite overwrite(PermissionScope scope, PermissionSubject subject) {
        var overwrite = new PermissionOverwrite();
        overwrite.setId(UUID.randomUUID());
        overwrite.setScope(scope);
        overwrite.setSubject(subject);
        return overwrite;
    }

    private static Tag tag() {
        var tag = new Tag();
        tag.setId(UUID.randomUUID());
        return tag;
    }
}
