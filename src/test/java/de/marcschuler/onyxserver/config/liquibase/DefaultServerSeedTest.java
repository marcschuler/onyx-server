package de.marcschuler.onyxserver.config.liquibase;

import de.marcschuler.onyxserver.data.*;
import de.marcschuler.onyxserver.data.permission.Permission;
import de.marcschuler.onyxserver.error.webclient.PermissionDeniedException;
import de.marcschuler.onyxserver.repository.InviteRepository;
import de.marcschuler.onyxserver.repository.PermissionOverwriteRepository;
import de.marcschuler.onyxserver.service.CryptoService;
import de.marcschuler.onyxserver.service.PermissionService;
import de.marcschuler.onyxserver.service.ServerService;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs the liquibase context "default-data" against an own empty in-memory database
 * and checks the seeded default server (changeSet 002-default-server)
 */
@SpringBootTest(properties = {
        "spring.liquibase.contexts=default-data",
        "spring.datasource.url=jdbc:h2:mem:default-server-seed"
})
@ActiveProfiles("test")
@Transactional
class DefaultServerSeedTest {

    @Autowired
    private ServerService serverService;
    @Autowired
    private InviteRepository inviteRepository;
    @Autowired
    private PermissionOverwriteRepository permissionOverwriteRepository;
    @Autowired
    private PermissionService permissionService;
    @Autowired
    private CryptoService cryptoService;
    @Autowired
    private Validator validator;

    @Test
    void seedsDefaultServer() {
        var servers = serverService.all();
        assertEquals(1, servers.size());
        var server = servers.getFirst();

        assertEquals(DefaultServerSecretsChange.SERVER_ID, server.getId());
        assertEquals("Onyx Server", server.getName());
        assertNotNull(server.getKeys(), "keys generated");
        assertDoesNotThrow(() -> cryptoService.importKeyPair(server.getKeys().toJSONString()));
        assertEquals(3, server.getDescription().size());
        assertFalse(server.getSettings().isNewUsersNeedInvite());
        assertEquals(List.of("👍", "👎", "❤️", "😂", "🔥", "🎉", "💀", "🤝", "👀"), server.getSettings().getReactionEmojis());

        assertEquals(List.of("General", "Gaming", "Team"), server.getSections().stream().map(Section::getName).toList());
        assertEquals(List.of("Announcements", "Lobby", "Gaming #1", "Gaming #2", "Mods", "Admins"),
                server.getSections().stream().flatMap(s -> s.getChannels().stream()).map(Channel::getName).toList());
        server.getSections().stream().flatMap(s -> s.getChannels().stream())
                .forEach(c -> assertNotNull(c.getChat(), "chat for " + c.getName()));

        var announcements = channel(server, "Announcements");
        assertEquals(Channel.VoiceMode.NONE, announcements.getVoiceMode());
        assertEquals(Channel.ChatMode.FULL, announcements.getChatMode());
        var lobby = channel(server, "Lobby");
        assertEquals(Channel.VoiceMode.FULL, lobby.getVoiceMode());
        assertEquals(Channel.ChatMode.TEMPORARY, lobby.getChatMode());

        assertEquals(List.of("Admin", "Mod"), server.getGroups().stream().map(Group::getName).sorted().toList());
    }

    @Test
    void seedsValidPermissionOverwrites() {
        var overwrites = permissionOverwriteRepository.findAll();
        assertEquals(13, overwrites.size());
        overwrites.forEach(overwrite ->
                assertEquals(Set.of(), validator.validate(overwrite), "overwrite " + overwrite.getId()));
    }

    @Test
    void everyoneChatsButOnlyReadsAnnouncementsAndCantSeeTeam() {
        var server = serverService.defaultServer();
        var user = user();

        assertAllowed(user, server, "Lobby", Permission.CHANNEL_CHAT_WRITE);
        assertAllowed(user, server, "Lobby", Permission.CHANNEL_CHAT_UPLOADFILE);
        assertAllowed(user, server, "Gaming #1", Permission.CHANNEL_INTERACT_JOIN);
        assertDenied(user, server, "Lobby", Permission.CHANNEL_CHAT_DELETE);

        assertAllowed(user, server, "Announcements", Permission.CHANNEL_CHAT_READ);
        assertAllowed(user, server, "Announcements", Permission.CHANNEL_CHAT_REACT);
        assertDenied(user, server, "Announcements", Permission.CHANNEL_CHAT_WRITE);
        assertDenied(user, server, "Announcements", Permission.CHANNEL_INTERACT_JOIN);

        assertDenied(user, server, "Mods", Permission.CHANNEL_VIEW);
        assertDenied(user, server, "Admins", Permission.CHANNEL_CHAT_READ);

        assertSectionAllowed(user, server, "General", Permission.SECTION_VIEW);
        assertSectionAllowed(user, server, "Gaming", Permission.SECTION_VIEW);
        assertSectionDenied(user, server, "Team", Permission.SECTION_VIEW);
    }

    @Test
    void modsWriteAnnouncementsAndSeeButCantUseAdminChannel() {
        var server = serverService.defaultServer();
        var mod = user(group(server, "Mod"));

        assertAllowed(mod, server, "Announcements", Permission.CHANNEL_CHAT_WRITE);
        assertAllowed(mod, server, "Lobby", Permission.CHANNEL_CHAT_DELETE);
        assertAllowed(mod, server, "Mods", Permission.CHANNEL_INTERACT_JOIN);

        assertAllowed(mod, server, "Admins", Permission.CHANNEL_VIEW);
        assertDenied(mod, server, "Admins", Permission.CHANNEL_INTERACT_JOIN);
        assertDenied(mod, server, "Admins", Permission.CHANNEL_CHAT_READ);

        assertSectionAllowed(mod, server, "Team", Permission.SECTION_VIEW);
    }

    @Test
    void adminsCanDoAnything() {
        var server = serverService.defaultServer();
        var admin = user(group(server, "Admin"));

        assertAllowed(admin, server, "Admins", Permission.CHANNEL_INTERACT_JOIN);
        assertAllowed(admin, server, "Announcements", Permission.CHANNEL_MANAGE_DELETE);
        assertDoesNotThrow(() -> permissionService.verifyAccess(admin, server, null, null, Permission.SERVER_MANAGE_NAME));
    }

    @Test
    void seedsSingleUseAdminInvite() {
        var invites = inviteRepository.findAll();
        assertEquals(1, invites.size());
        var invite = invites.getFirst();

        assertEquals(16, invite.getCode().length());
        assertEquals(1, invite.getMaxUsages());
        assertEquals(0, invite.getUsages());
        assertTrue(invite.getEndDate().isAfter(LocalDateTime.now().plusDays(13)));
        assertEquals(DefaultServerSecretsChange.ADMIN_GROUP_ID, invite.getGroups().getFirst().getId());
    }

    private void assertAllowed(User user, Server server, String channelName, Permission permission) {
        var channel = channel(server, channelName);
        assertDoesNotThrow(() -> permissionService.verifyAccess(user, server, channel.getSection(), channel, permission),
                permission + " in " + channelName);
    }

    private void assertDenied(User user, Server server, String channelName, Permission permission) {
        var channel = channel(server, channelName);
        assertThrows(PermissionDeniedException.class,
                () -> permissionService.verifyAccess(user, server, channel.getSection(), channel, permission),
                permission + " in " + channelName);
    }

    private void assertSectionAllowed(User user, Server server, String sectionName, Permission permission) {
        var section = section(server, sectionName);
        assertDoesNotThrow(() -> permissionService.verifyAccess(user, server, section, null, permission),
                permission + " in " + sectionName);
    }

    private void assertSectionDenied(User user, Server server, String sectionName, Permission permission) {
        var section = section(server, sectionName);
        assertThrows(PermissionDeniedException.class,
                () -> permissionService.verifyAccess(user, server, section, null, permission),
                permission + " in " + sectionName);
    }

    private static Section section(Server server, String name) {
        return server.getSections().stream()
                .filter(section -> section.getName().equals(name))
                .findFirst().orElseThrow();
    }

    private static User user(Group... groups) {
        var user = new User();
        user.setId("test-user");
        user.setGroups(Set.of(groups));
        return user;
    }

    private static Group group(Server server, String name) {
        return server.getGroups().stream().filter(g -> g.getName().equals(name)).findFirst().orElseThrow();
    }

    private static Channel channel(Server server, String name) {
        return server.getSections().stream().flatMap(s -> s.getChannels().stream())
                .filter(c -> c.getName().equals(name)).findFirst().orElseThrow();
    }
}
