package de.marcschuler.onyxserver.config.liquibase;

import de.marcschuler.onyxserver.OnyxTest;
import de.marcschuler.onyxserver.TestService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Runs the backfill of changeSet 004-file-scope-backfill against files as they existed before,
 * when files were not attached to anything
 */
@OnyxTest
class FileScopeBackfillTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DataSource dataSource;

    @Test
    void attachesExistingFilesToWhatReferencesThem() throws SQLException {
        var avatar = insertFile(TestService.USER_ADMIN_ID);
        var serverIcon = insertFile(TestService.USER_ADMIN_ID);
        var groupIcon = insertFile(TestService.USER_ADMIN_ID);
        var description = insertFile(TestService.USER_ADMIN_ID);
        var inMessage = insertFile(TestService.USER_ADMIN_ID);
        var inMessageAndAvatar = insertFile(null);
        var unused = insertFile(null);

        jdbcTemplate.update("UPDATE SERVER_USERS SET AVATAR_ID = ? WHERE ID = ?", avatar, TestService.USER_ADMIN_ID);
        jdbcTemplate.update("UPDATE SERVER_USERS SET AVATAR_ID = ? WHERE ID = ?", inMessageAndAvatar, TestService.USER_USER_ID);
        jdbcTemplate.update("UPDATE SERVER SET ICON_ID = ? WHERE ID = ?", serverIcon, TestService.SERVER_ID);
        jdbcTemplate.update("UPDATE SERVER_GROUP SET ICON_ID = ? WHERE ID = ?", groupIcon, TestService.GROUP_ADMIN_ID);
        jdbcTemplate.update("INSERT INTO SERVER_DESCRIPTION (SERVER_ID, DESCRIPTION_ID, DESCRIPTION_ORDER) VALUES (?, ?, 1)",
                TestService.SERVER_ID, insertFileContent(description));
        var messageId = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO MESSAGE (ID, TIMESTAMP, CHAT_ID, USER_ID) VALUES (?, CURRENT_TIMESTAMP, ?, ?)",
                messageId, TestService.CHAT_LOBBY_ID, TestService.USER_ADMIN_ID);
        for (var file : List.of(inMessage, inMessageAndAvatar))
            jdbcTemplate.update("INSERT INTO MESSAGE_CONTENT (MESSAGE_ID, CONTENT_ID) VALUES (?, ?)", messageId, insertFileContent(file));

        try (var connection = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/changelog/data/004_file-scope-backfill.sql"));
        }

        assertScope(avatar, "USER_AVATAR", null);
        assertScope(serverIcon, "SERVER", null);
        assertScope(description, "SERVER", null);
        assertScope(groupIcon, "GROUP_ICON", null);
        assertScope(inMessage, "CHAT", TestService.CHAT_LOBBY_ID);
        assertScope(inMessageAndAvatar, "USER_AVATAR", null);
        assertScope(unused, "UNATTACHED", null);

        // server-managed files do not belong to any user, all others keep their owner
        assertOwner(serverIcon, null);
        assertOwner(description, null);
        assertOwner(groupIcon, null);
        assertOwner(avatar, TestService.USER_ADMIN_ID);
        assertOwner(inMessage, TestService.USER_ADMIN_ID);
    }

    /**
     * Inserts a file like it was stored before the scope existed
     */
    private UUID insertFile(String ownerId) {
        var id = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO FILE (ID, CREATED, SIZE, CONTENT_TYPE, FILENAME, HASH, OWNER_ID) VALUES (?, CURRENT_TIMESTAMP, 1, 'text/plain', 'file.txt', ?, ?)",
                id, "hash-" + id, ownerId);
        return id;
    }

    private void assertOwner(UUID fileId, String ownerId) {
        assertEquals(ownerId, jdbcTemplate.queryForObject("SELECT OWNER_ID FROM FILE WHERE ID = ?", String.class, fileId),
                "owner of " + fileId);
    }

    private UUID insertFileContent(UUID fileId) {
        var id = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO FILE_MESSAGE_CONTENT (ID, FILE_ID) VALUES (?, ?)", id, fileId);
        return id;
    }

    private void assertScope(UUID fileId, String scope, UUID chatId) {
        var row = jdbcTemplate.queryForMap("SELECT SCOPE, CHAT_ID FROM FILE WHERE ID = ?", fileId);
        assertEquals(scope, row.get("SCOPE"), "scope of " + fileId);
        assertEquals(chatId, row.get("CHAT_ID"), "chat of " + fileId);
    }
}
