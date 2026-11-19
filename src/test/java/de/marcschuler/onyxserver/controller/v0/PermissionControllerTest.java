package de.marcschuler.onyxserver.controller.v0;

import de.marcschuler.onyxserver.OnyxTest;
import de.marcschuler.onyxserver.TestService;
import de.marcschuler.onyxserver.data.permission.Permission;
import de.marcschuler.onyxserver.data.permission.PermissionScope;
import de.marcschuler.onyxserver.data.permission.PermissionSubject;
import de.marcschuler.onyxserver.dto.data.PermissionOverwriteDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static de.marcschuler.onyxserver.data.permission.Permission.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@OnyxTest
class PermissionControllerTest {

    private static final ParameterizedTypeReference<List<PermissionOverwriteDTO>> LIST = new ParameterizedTypeReference<>() {
    };

    @LocalServerPort
    private int port;

    @Autowired
    private TestService testService;

    private RestClient admin;
    private RestClient user;

    @BeforeEach
    void setUp() {
        admin = client(testService.userAdmin());
        user = client(testService.userUser());
    }

    @Test
    void listIsInEvaluationOrder() {
        var overwrites = admin.get().uri("/v0/permission").retrieve().body(LIST);

        assertNotNull(overwrites);
        assertEquals(5, overwrites.size());
        var order = Comparator.comparing(PermissionOverwriteDTO::getScope).thenComparing(PermissionOverwriteDTO::getSubject);
        assertEquals(overwrites.stream().sorted(order).toList(), overwrites);
        assertEquals(PermissionScope.SERVER, overwrites.getFirst().getScope());
        assertEquals(PermissionSubject.EVERYONE, overwrites.getFirst().getSubject());
        assertEquals(PermissionScope.CHANNEL, overwrites.getLast().getScope());
    }

    @Test
    void createGetEditDelete() {
        var dto = new PermissionOverwriteDTO();
        dto.setScope(PermissionScope.CHANNEL);
        dto.setChannelId(TestService.CHANNEL_LOBBY_ID);
        dto.setSubject(PermissionSubject.USER);
        dto.setUserId(TestService.USER_USER_ID);
        dto.setDeny(Set.of(CHANNEL_CHAT_WRITE));

        var created = admin.post().uri("/v0/permission").body(dto).retrieve().body(PermissionOverwriteDTO.class);
        assertNotNull(created);
        assertNotNull(created.getId());
        assertEquals(Set.of(CHANNEL_CHAT_WRITE), created.getDeny());

        var fetched = admin.get().uri("/v0/permission/{id}", created.getId()).retrieve().body(PermissionOverwriteDTO.class);
        assertEquals(created, fetched);

        created.setDeny(Set.of());
        created.setAllow(Set.of(CHANNEL_CHAT_UPLOADFILE));
        var edited = admin.put().uri("/v0/permission/{id}", created.getId()).body(created).retrieve().body(PermissionOverwriteDTO.class);
        assertNotNull(edited);
        assertEquals(Set.of(CHANNEL_CHAT_UPLOADFILE), edited.getAllow());
        assertEquals(Set.of(), edited.getDeny());

        admin.delete().uri("/v0/permission/{id}", created.getId()).retrieve().toBodilessEntity();
        assertStatus(HttpStatus.NOT_FOUND, () -> admin.get().uri("/v0/permission/{id}", created.getId()).retrieve().toBodilessEntity());
    }

    @Test
    void invalidOverwriteIsRejected() {
        var dto = new PermissionOverwriteDTO();
        dto.setScope(PermissionScope.SERVER);
        dto.setSubject(PermissionSubject.EVERYONE);
        dto.setAllow(Set.of(ADMINISTRATOR));

        assertStatus(HttpStatus.BAD_REQUEST, () -> admin.post().uri("/v0/permission").body(dto).retrieve().toBodilessEntity());
    }

    @Test
    void unknownReferenceIsRejected() {
        var dto = new PermissionOverwriteDTO();
        dto.setScope(PermissionScope.SERVER);
        dto.setSubject(PermissionSubject.GROUP);
        dto.setGroupId(UUID.randomUUID());
        dto.setAllow(Set.of(CHANNEL_VIEW));

        assertStatus(HttpStatus.BAD_REQUEST, () -> admin.post().uri("/v0/permission").body(dto).retrieve().toBodilessEntity());
    }

    @Test
    void invalidEditKeepsTheStoredOverwrite() {
        var everyone = admin.get().uri("/v0/permission").retrieve().body(LIST).getFirst();
        var before = Set.copyOf(everyone.getAllow());

        everyone.setAllow(Set.of(ADMINISTRATOR));
        assertStatus(HttpStatus.BAD_REQUEST,
                () -> admin.put().uri("/v0/permission/{id}", everyone.getId()).body(everyone).retrieve().toBodilessEntity());

        var stored = admin.get().uri("/v0/permission/{id}", everyone.getId()).retrieve().body(PermissionOverwriteDTO.class);
        assertNotNull(stored);
        assertEquals(before, stored.getAllow());
    }

    @Test
    void unknownIdIsNotFound() {
        assertStatus(HttpStatus.NOT_FOUND, () -> admin.get().uri("/v0/permission/{id}", UUID.randomUUID()).retrieve().toBodilessEntity());
        assertStatus(HttpStatus.NOT_FOUND, () -> admin.delete().uri("/v0/permission/{id}", UUID.randomUUID()).retrieve().toBodilessEntity());
    }

    @Test
    void normalUserIsDenied() {
        var dto = new PermissionOverwriteDTO();
        dto.setScope(PermissionScope.SERVER);
        dto.setSubject(PermissionSubject.USER);
        dto.setUserId(TestService.USER_USER_ID);
        dto.setAllow(Set.of(Permission.SERVER));

        assertStatus(HttpStatus.FORBIDDEN, () -> user.get().uri("/v0/permission").retrieve().toBodilessEntity());
        assertStatus(HttpStatus.FORBIDDEN, () -> user.post().uri("/v0/permission").body(dto).retrieve().toBodilessEntity());
    }

    @Test
    void serverPermissionGivesAccess() {
        var dto = new PermissionOverwriteDTO();
        dto.setScope(PermissionScope.SERVER);
        dto.setSubject(PermissionSubject.USER);
        dto.setUserId(TestService.USER_USER_ID);
        dto.setAllow(Set.of(SERVER_PERMISSION));
        admin.post().uri("/v0/permission").body(dto).retrieve().toBodilessEntity();

        var overwrites = user.get().uri("/v0/permission").retrieve().body(LIST);
        assertNotNull(overwrites);
        assertEquals(6, overwrites.size());
    }

    @Test
    void anonymousIsRejected() {
        var anonymous = RestClient.create("http://localhost:" + port);

        var exception = assertThrows(HttpClientErrorException.class,
                () -> anonymous.get().uri("/v0/permission").retrieve().toBodilessEntity());
        assertTrue(exception.getStatusCode() == HttpStatus.UNAUTHORIZED || exception.getStatusCode() == HttpStatus.FORBIDDEN,
                exception.getStatusCode().toString());
    }

    private RestClient client(de.marcschuler.onyxserver.data.User user) {
        return RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultHeader("Authorization", testService.bearerToken(user))
                .build();
    }

    private static void assertStatus(HttpStatus status, Executable executable) {
        var exception = assertThrows(HttpClientErrorException.class, executable);
        assertEquals(status, exception.getStatusCode());
    }
}
