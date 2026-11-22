package de.marcschuler.onyxserver.data.permission.validation;

import de.marcschuler.onyxserver.data.Channel;
import de.marcschuler.onyxserver.data.Group;
import de.marcschuler.onyxserver.data.Section;
import de.marcschuler.onyxserver.data.Server;
import de.marcschuler.onyxserver.data.Tag;
import de.marcschuler.onyxserver.data.User;
import de.marcschuler.onyxserver.data.permission.Permission;
import de.marcschuler.onyxserver.data.permission.PermissionOverwrite;
import de.marcschuler.onyxserver.data.permission.PermissionScope;
import de.marcschuler.onyxserver.data.permission.PermissionSubject;
import de.marcschuler.onyxserver.data.permission.ResourceLimit;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static de.marcschuler.onyxserver.data.permission.Permission.*;
import static org.junit.jupiter.api.Assertions.*;

class PermissionOverwriteValidatorTest {

    private static jakarta.validation.ValidatorFactory factory;
    private static Validator validator;

    private Server server;
    private Section section;
    private Channel channel;
    private Group group;

    @BeforeAll
    static void createValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        factory.close();
    }

    @BeforeEach
    void setUp() {
        server = server();
        section = new Section();
        section.setId(UUID.randomUUID());
        section.setServer(server);
        channel = new Channel();
        channel.setId(UUID.randomUUID());
        channel.setSection(section);
        group = new Group();
        group.setId(UUID.randomUUID());
        server.getGroups().add(group);
    }

    @Test
    void validOverwrites() {
        assertValid(allow(serverWide(), CHANNEL_VIEW, SELF));

        var sectionOverwrite = overwrite(PermissionScope.SECTION, PermissionSubject.GROUP);
        sectionOverwrite.setSection(section);
        sectionOverwrite.setGroup(group);
        assertValid(allow(sectionOverwrite, SECTION_EDIT, CHANNEL_CHAT));

        var channelOverwrite = overwrite(PermissionScope.CHANNEL, PermissionSubject.USER);
        channelOverwrite.setChannel(channel);
        channelOverwrite.setUser(user());
        assertValid(deny(channelOverwrite, CHANNEL_CHAT_WRITE));

        var tagOverwrite = overwrite(PermissionScope.TAG, PermissionSubject.EVERYONE);
        tagOverwrite.getTags().add(tag());
        assertValid(deny(tagOverwrite, CHANNEL_VIEW));
    }

    @Test
    void serverScopeRequiresNoTarget() {
        var overwrite = allow(serverWide(), CHANNEL_VIEW);
        overwrite.setChannel(channel);

        assertInvalid(overwrite, "scope");
    }

    @Test
    void scopeRequiresItsTarget() {
        assertInvalid(allow(overwrite(PermissionScope.SECTION, PermissionSubject.EVERYONE), CHANNEL_VIEW), "scope");
        assertInvalid(allow(overwrite(PermissionScope.CHANNEL, PermissionSubject.EVERYONE), CHANNEL_VIEW), "scope");
        assertInvalid(allow(overwrite(PermissionScope.TAG, PermissionSubject.EVERYONE), CHANNEL_VIEW), "scope");

        var twoTargets = allow(overwrite(PermissionScope.CHANNEL, PermissionSubject.EVERYONE), CHANNEL_VIEW);
        twoTargets.setChannel(channel);
        twoTargets.setSection(section);
        assertInvalid(twoTargets, "scope");
    }

    @Test
    void subjectRequiresItsTarget() {
        assertInvalid(allow(overwrite(PermissionScope.SERVER, PermissionSubject.GROUP), CHANNEL_VIEW), "subject");
        assertInvalid(allow(overwrite(PermissionScope.SERVER, PermissionSubject.USER), CHANNEL_VIEW), "subject");

        var everyoneWithGroup = allow(serverWide(), CHANNEL_VIEW);
        everyoneWithGroup.setGroup(group);
        assertInvalid(everyoneWithGroup, "subject");
    }

    @Test
    void targetsMustBelongToTheServer() {
        var otherServer = server();

        var foreignSection = new Section();
        foreignSection.setId(UUID.randomUUID());
        foreignSection.setServer(otherServer);
        var sectionOverwrite = allow(overwrite(PermissionScope.SECTION, PermissionSubject.EVERYONE), CHANNEL_VIEW);
        sectionOverwrite.setSection(foreignSection);
        assertInvalid(sectionOverwrite, "section");

        var foreignChannel = new Channel();
        foreignChannel.setId(UUID.randomUUID());
        foreignChannel.setSection(foreignSection);
        var channelOverwrite = allow(overwrite(PermissionScope.CHANNEL, PermissionSubject.EVERYONE), CHANNEL_VIEW);
        channelOverwrite.setChannel(foreignChannel);
        assertInvalid(channelOverwrite, "channel");

        var foreignGroup = new Group();
        foreignGroup.setId(UUID.randomUUID());
        var groupOverwrite = allow(overwrite(PermissionScope.SERVER, PermissionSubject.GROUP), CHANNEL_VIEW);
        groupOverwrite.setGroup(foreignGroup);
        assertInvalid(groupOverwrite, "group");
    }

    @Test
    void emptyOverwriteIsInvalid() {
        assertInvalid(serverWide(), "allow");
    }

    @Test
    void limitAloneIsEnough() {
        var overwrite = serverWide();
        overwrite.getLimits().put(ResourceLimit.UPLOAD_MAX_BYTES, 5L);

        assertValid(overwrite);
    }

    @Test
    void permissionCannotBeAllowedAndDenied() {
        var overwrite = deny(allow(serverWide(), CHANNEL_CHAT_WRITE), CHANNEL_CHAT_WRITE);

        assertInvalid(overwrite, "deny");
    }

    @Test
    void parentAndChildMayBeSplit() {
        assertValid(deny(allow(serverWide(), CHANNEL_CHAT), CHANNEL_CHAT_DELETE));
    }

    @Test
    void permissionsMustFitTheScope() {
        var channelOverwrite = overwrite(PermissionScope.CHANNEL, PermissionSubject.EVERYONE);
        channelOverwrite.setChannel(channel);
        assertInvalid(allow(channelOverwrite, SECTION_EDIT), "allow");

        var sectionOverwrite = overwrite(PermissionScope.SECTION, PermissionSubject.EVERYONE);
        sectionOverwrite.setSection(section);
        assertInvalid(deny(sectionOverwrite, SERVER_MANAGE_NAME), "deny");
        assertInvalid(deny(sectionOverwrite, SELF_AVATAR), "deny");

        var tagOverwrite = overwrite(PermissionScope.TAG, PermissionSubject.EVERYONE);
        tagOverwrite.getTags().add(tag());
        assertInvalid(allow(tagOverwrite, USER_KICK), "allow");
    }

    @Test
    void administratorCannotBeDenied() {
        var overwrite = overwrite(PermissionScope.SERVER, PermissionSubject.GROUP);
        overwrite.setGroup(group);

        assertInvalid(deny(overwrite, ADMINISTRATOR), "deny");
    }

    @Test
    void administratorOnlyServerWide() {
        var overwrite = overwrite(PermissionScope.SECTION, PermissionSubject.GROUP);
        overwrite.setSection(section);
        overwrite.setGroup(group);

        assertInvalid(allow(overwrite, ADMINISTRATOR), "allow");
    }

    @Test
    void administratorNotForEveryone() {
        assertInvalid(allow(serverWide(), ADMINISTRATOR), "allow");

        var forGroup = overwrite(PermissionScope.SERVER, PermissionSubject.GROUP);
        forGroup.setGroup(group);
        assertValid(allow(forGroup, ADMINISTRATOR));
    }

    @Test
    void limitsMustNotBeNegative() {
        var overwrite = serverWide();
        overwrite.getLimits().put(ResourceLimit.UPLOAD_MAX_BYTES, -1L);

        assertInvalid(overwrite, "limits");
    }

    @Test
    void limitsMustFitTheScope() {
        var overwrite = overwrite(PermissionScope.CHANNEL, PermissionSubject.EVERYONE);
        overwrite.setChannel(channel);
        overwrite.getLimits().put(ResourceLimit.UPLOAD_MAX_BYTES, 5L);
        assertValid(overwrite);

        overwrite.getLimits().put(ResourceLimit.STORAGE_QUOTA_BYTES, 5L);
        assertInvalid(overwrite, "limits");
    }

    @Test
    void scopeAndSubjectAreRequired() {
        var overwrite = allow(serverWide(), CHANNEL_VIEW);
        overwrite.setScope(null);
        overwrite.setSubject(null);

        var properties = properties(validator.validate(overwrite));
        assertTrue(properties.containsAll(Set.of("scope", "subject")), properties.toString());
    }

    private void assertValid(PermissionOverwrite overwrite) {
        var violations = validator.validate(overwrite);
        assertTrue(violations.isEmpty(), violations.toString());
    }

    private void assertInvalid(PermissionOverwrite overwrite, String property) {
        var properties = properties(validator.validate(overwrite));
        assertEquals(Set.of(property), properties);
    }

    private static Set<String> properties(Set<ConstraintViolation<PermissionOverwrite>> violations) {
        return violations.stream().map(v -> v.getPropertyPath().toString()).collect(Collectors.toSet());
    }

    private PermissionOverwrite serverWide() {
        return overwrite(PermissionScope.SERVER, PermissionSubject.EVERYONE);
    }

    private PermissionOverwrite overwrite(PermissionScope scope, PermissionSubject subject) {
        var overwrite = new PermissionOverwrite();
        overwrite.setServer(server);
        overwrite.setScope(scope);
        overwrite.setSubject(subject);
        return overwrite;
    }

    private static PermissionOverwrite allow(PermissionOverwrite overwrite, Permission... permissions) {
        overwrite.getAllow().addAll(Set.of(permissions));
        return overwrite;
    }

    private static PermissionOverwrite deny(PermissionOverwrite overwrite, Permission... permissions) {
        overwrite.getDeny().addAll(Set.of(permissions));
        return overwrite;
    }

    private static Server server() {
        var server = new Server();
        server.setId(UUID.randomUUID());
        return server;
    }

    private static Tag tag() {
        var tag = new Tag();
        tag.setId(UUID.randomUUID());
        tag.setName("tag");
        return tag;
    }

    private static User user() {
        var user = new User();
        user.setId("user");
        return user;
    }
}
