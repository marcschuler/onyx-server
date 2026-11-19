package de.marcschuler.onyxserver.data.permission;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;

import static de.marcschuler.onyxserver.data.permission.Permission.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The structure derived from the names of {@link Permission}: parents, roots, leaves and prechecks
 */
class PermissionTest {

    @Test
    void parentAndRootFollowTheName() {
        assertEquals(CHANNEL_CHAT, CHANNEL_CHAT_WRITE.getParent());
        assertEquals(CHANNEL, CHANNEL_CHAT_WRITE.getRoot());
        assertEquals(CHANNEL, CHANNEL_CHAT.getParent());
        assertEquals(CHANNEL, CHANNEL_CHAT.getRoot());
        assertEquals(USER_BAN, USER_BAN_TEMPORARY.getParent());
    }

    @Test
    void rootsHaveNoParent() {
        for (var root : new Permission[]{ADMINISTRATOR, SERVER, SECTION, CHANNEL, USER, SELF}) {
            assertNull(root.getParent(), root.name());
            assertNull(root.getRoot(), root.name());
        }
    }

    @Test
    void everyPermissionBelongsToAKnownRoot() {
        var roots = new HashSet<>(Arrays.asList(ADMINISTRATOR, SERVER, SECTION, CHANNEL, USER, SELF));
        for (var permission : Permission.values()) {
            var root = permission.getRoot() != null ? permission.getRoot() : permission;
            assertTrue(roots.contains(root), permission + " has unknown root " + root);
        }
    }

    @Test
    void onlyPermissionsWithoutChildrenAreLeaves() {
        assertFalse(CHANNEL.isLeaf());
        assertFalse(CHANNEL_CHAT.isLeaf());
        assertFalse(USER_KICK.isLeaf());
        assertTrue(CHANNEL_CHAT_WRITE.isLeaf());
        assertTrue(ADMINISTRATOR.isLeaf());

        for (var permission : Permission.values()) {
            var hasChildren = Arrays.stream(Permission.values()).anyMatch(other -> other.getParent() == permission);
            assertEquals(!hasChildren, permission.isLeaf(), permission.name());
        }
    }

    @Test
    void everyChannelPermissionNeedsChannelView() {
        for (var permission : Permission.values()) {
            if (permission.getRoot() != CHANNEL || permission == CHANNEL_VIEW)
                continue;
            assertEquals(CHANNEL_VIEW, permission.getPrecheck(), permission.name());
        }
        assertNull(CHANNEL_VIEW.getPrecheck());
        assertNull(CHANNEL.getPrecheck());
    }

    @Test
    void prechecksAreLeavesAndEndEventually() {
        for (var permission : Permission.values()) {
            var seen = new HashSet<Permission>();
            for (var precheck = permission.getPrecheck(); precheck != null; precheck = precheck.getPrecheck()) {
                assertTrue(precheck.isLeaf(), "precheck " + precheck + " of " + permission + " is no leaf");
                assertTrue(seen.add(precheck), "precheck cycle at " + permission);
            }
        }
    }
}
