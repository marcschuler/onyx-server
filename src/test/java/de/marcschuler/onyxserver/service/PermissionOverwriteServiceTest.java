package de.marcschuler.onyxserver.service;

import de.marcschuler.onyxserver.OnyxTest;
import de.marcschuler.onyxserver.TestService;
import de.marcschuler.onyxserver.data.Tag;
import de.marcschuler.onyxserver.data.permission.PermissionScope;
import de.marcschuler.onyxserver.data.permission.PermissionSubject;
import de.marcschuler.onyxserver.data.permission.ResourceLimit;
import de.marcschuler.onyxserver.dto.data.PermissionOverwriteDTO;
import de.marcschuler.onyxserver.repository.PermissionOverwriteRepository;
import de.marcschuler.onyxserver.repository.TagRepository;
import de.marcschuler.onyxserver.service.websocket.ServerStateChangedEvent;
import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static de.marcschuler.onyxserver.data.permission.Permission.*;
import static org.junit.jupiter.api.Assertions.*;

@OnyxTest
@Transactional
@RecordApplicationEvents
class PermissionOverwriteServiceTest {

    @Autowired
    private PermissionOverwriteService permissionOverwriteService;
    @Autowired
    private PermissionOverwriteRepository permissionOverwriteRepository;
    @Autowired
    private TagRepository tagRepository;
    @Autowired
    private ServerService serverService;
    @Autowired
    private TestService testService;
    @Autowired
    private ApplicationEvents applicationEvents;

    @Test
    void allReturnsTheOverwritesOfTheServer() {
        assertEquals(5, permissionOverwriteService.all(serverService.defaultServer()).size());
    }

    @Test
    void createSavesTheOverwrite() {
        var dto = dto(PermissionScope.CHANNEL, PermissionSubject.GROUP);
        dto.setChannelId(TestService.CHANNEL_LOBBY_ID);
        dto.setGroupId(TestService.GROUP_MOD_ID);
        dto.setAllow(Set.of(CHANNEL_CHAT_WRITE));
        dto.setDeny(Set.of(CHANNEL_CHAT_REACT));
        dto.setLimits(Map.of(ResourceLimit.UPLOAD_MAX_BYTES, 1234L));

        var created = permissionOverwriteService.create(serverService.defaultServer(), dto);

        var stored = permissionOverwriteRepository.findById(created.getId()).orElseThrow();
        assertEquals(TestService.SERVER_ID, stored.getServer().getId());
        assertEquals(PermissionScope.CHANNEL, stored.getScope());
        assertEquals(TestService.CHANNEL_LOBBY_ID, stored.getChannel().getId());
        assertEquals(TestService.GROUP_MOD_ID, stored.getGroup().getId());
        assertEquals(Set.of(CHANNEL_CHAT_WRITE), stored.getAllow());
        assertEquals(Set.of(CHANNEL_CHAT_REACT), stored.getDeny());
        assertEquals(Map.of(ResourceLimit.UPLOAD_MAX_BYTES, 1234L), stored.getLimits());
        assertEquals(1, applicationEvents.stream(ServerStateChangedEvent.class).count(), "clients are updated");
    }

    @Test
    void createForTagsAndUsers() {
        var tag = new Tag();
        tag.setId(UUID.randomUUID()); // Tag has no generated id
        tag.setName("archived");
        tag = tagRepository.save(tag);

        var dto = dto(PermissionScope.TAG, PermissionSubject.USER);
        dto.setTagIds(List.of(tag.getId()));
        dto.setUserId(TestService.USER_USER_ID);
        dto.setDeny(Set.of(CHANNEL_CHAT_WRITE));

        var created = permissionOverwriteService.create(serverService.defaultServer(), dto);

        assertEquals(List.of(tag.getId()), created.getTags().stream().map(Tag::getId).toList());
        assertEquals(TestService.USER_USER_ID, created.getUser().getId());
    }

    @Test
    void createRejectsInvalidOverwrites() {
        var count = permissionOverwriteRepository.count();
        var dto = dto(PermissionScope.SERVER, PermissionSubject.EVERYONE);
        dto.setAllow(Set.of(ADMINISTRATOR));

        assertThrows(ConstraintViolationException.class,
                () -> permissionOverwriteService.create(serverService.defaultServer(), dto));
        assertEquals(count, permissionOverwriteRepository.count());
    }

    @Test
    void createRejectsUnknownReferences() {
        var server = serverService.defaultServer();

        var unknownGroup = dto(PermissionScope.SERVER, PermissionSubject.GROUP);
        unknownGroup.setGroupId(UUID.randomUUID());
        unknownGroup.setAllow(Set.of(CHANNEL_VIEW));
        assertBadRequest(() -> permissionOverwriteService.create(server, unknownGroup));

        var unknownChannel = dto(PermissionScope.CHANNEL, PermissionSubject.EVERYONE);
        unknownChannel.setChannelId(UUID.randomUUID());
        unknownChannel.setAllow(Set.of(CHANNEL_VIEW));
        assertBadRequest(() -> permissionOverwriteService.create(server, unknownChannel));

        var unknownTag = dto(PermissionScope.TAG, PermissionSubject.EVERYONE);
        unknownTag.setTagIds(List.of(UUID.randomUUID()));
        unknownTag.setAllow(Set.of(CHANNEL_VIEW));
        assertBadRequest(() -> permissionOverwriteService.create(server, unknownTag));

        var unknownUser = dto(PermissionScope.SERVER, PermissionSubject.USER);
        unknownUser.setUserId("nobody");
        unknownUser.setAllow(Set.of(CHANNEL_VIEW));
        assertBadRequest(() -> permissionOverwriteService.create(server, unknownUser));
    }

    @Test
    void editReplacesEverything() {
        var overwrite = modOverwrite();

        var dto = dto(PermissionScope.SECTION, PermissionSubject.GROUP);
        dto.setSectionId(TestService.SECTION_LOBBY_ID);
        dto.setGroupId(TestService.GROUP_MOD_ID);
        dto.setDeny(Set.of(CHANNEL_CHAT_WRITE));
        permissionOverwriteService.edit(overwrite, dto);

        var stored = permissionOverwriteRepository.findById(overwrite.getId()).orElseThrow();
        assertEquals(PermissionScope.SECTION, stored.getScope());
        assertEquals(TestService.SECTION_LOBBY_ID, stored.getSection().getId());
        assertEquals(Set.of(), stored.getAllow());
        assertEquals(Set.of(CHANNEL_CHAT_WRITE), stored.getDeny());
    }

    @Test
    void deleteRemovesTheOverwrite() {
        var overwrite = modOverwrite();

        permissionOverwriteService.delete(overwrite);

        assertTrue(permissionOverwriteRepository.findById(overwrite.getId()).isEmpty());
        assertEquals(List.of(ServerStateChangedEvent.all()), applicationEvents.stream(ServerStateChangedEvent.class).toList());
    }

    /**
     * The server-wide overwrite of the group Mod from sql/base.sql
     */
    private de.marcschuler.onyxserver.data.permission.PermissionOverwrite modOverwrite() {
        return permissionOverwriteRepository.findAll().stream()
                .filter(o -> o.getScope() == PermissionScope.SERVER && o.getGroup() != null
                        && o.getGroup().getId().equals(TestService.GROUP_MOD_ID))
                .findFirst().orElseThrow();
    }

    private static void assertBadRequest(org.junit.jupiter.api.function.Executable executable) {
        var exception = assertThrows(ResponseStatusException.class, executable);
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
    }

    private static PermissionOverwriteDTO dto(PermissionScope scope, PermissionSubject subject) {
        var dto = new PermissionOverwriteDTO();
        dto.setScope(scope);
        dto.setSubject(subject);
        return dto;
    }
}
