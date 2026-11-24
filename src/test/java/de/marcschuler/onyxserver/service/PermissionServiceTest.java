package de.marcschuler.onyxserver.service;

import de.marcschuler.onyxserver.TestService;
import de.marcschuler.onyxserver.config.LimitConfig;
import de.marcschuler.onyxserver.config.SecurityConfig;
import de.marcschuler.onyxserver.data.*;
import de.marcschuler.onyxserver.data.permission.*;
import de.marcschuler.onyxserver.error.webclient.PermissionDeniedException;
import de.marcschuler.onyxserver.repository.PermissionOverwriteRepository;
import de.marcschuler.onyxserver.repository.ServerRepository;
import de.marcschuler.onyxserver.repository.UserRepository;
import de.marcschuler.onyxserver.webclient.WebClient;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.*;

import static de.marcschuler.onyxserver.data.permission.Permission.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Evaluation of permission overwrites, without a database: the overwrites of the server are given in memory.
 * <p>
 * Fixture: {@code section} holds {@code channel} and {@code neighbour}, {@code otherSection} holds {@code foreign}.
 * {@code user} is in group {@code members}; {@code mods} is a second group the user is not in (unless a test adds it).
 */
@ExtendWith(MockitoExtension.class)
class PermissionServiceTest {

    private static final long DEFAULT_UPLOAD = 1_000;
    private static final long MAX_UPLOAD = 10_000;

    @Mock
    private PermissionOverwriteRepository overwriteRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private ServerRepository serverRepository;

    private PermissionService permissionService;

    private final List<PermissionOverwrite> overwrites = new ArrayList<>();

    private Server server;
    private Section section;
    private Section otherSection;
    private Channel channel;
    private Channel neighbour;
    private Channel foreign;
    private Group members;
    private Group mods;
    private User user;

    @BeforeEach
    void setUp() {
        var limitConfig = new LimitConfig();
        for (var limit : ResourceLimit.values()) {
            limitConfig.getDefaults().put(limit, DEFAULT_UPLOAD);
            limitConfig.getMax().put(limit, MAX_UPLOAD);
        }
        permissionService = new PermissionService(overwriteRepository, limitConfig, userRepository, serverRepository);

        server = new Server();
        server.setId(UUID.randomUUID());
        section = section("section");
        otherSection = section("other section");
        channel = channel("channel", section);
        neighbour = channel("neighbour", section);
        foreign = channel("foreign", otherSection);

        members = group("members");
        mods = group("mods");
        user = new User();
        user.setId("user");
        user.getGroups().add(members);

        lenient().when(overwriteRepository.findByServerIs(server)).thenReturn(overwrites);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    /*
        Basics
     */

    @Test
    void deniedIfNothingIsSet() {
        assertDenied(channel, CHANNEL_CHAT_READ);
        assertDeniedOnServer(SELF_AVATAR);
    }

    @Test
    void serverWideAllowForEveryone() {
        allow(null, null, CHANNEL_VIEW, CHANNEL_CHAT_READ, SELF_AVATAR);

        assertAllowed(channel, CHANNEL_CHAT_READ);
        assertAllowed(foreign, CHANNEL_CHAT_READ);
        assertAllowedOnServer(SELF_AVATAR);
        assertDenied(channel, CHANNEL_CHAT_WRITE);
    }

    @Test
    void parentGrantsAllChildren() {
        allow(null, null, CHANNEL);

        assertAllowed(channel, CHANNEL_CHAT_WRITE);
        assertAllowed(channel, CHANNEL_INTERACT_JOIN);
        assertDeniedOnServer(SERVER_MANAGE_NAME);
    }

    @Test
    void mostSpecificEntryWinsWithinOneOverwrite() {
        var overwrite = overwrite(null, null);
        overwrite.getAllow().add(CHANNEL);
        overwrite.getDeny().add(CHANNEL_CHAT);
        overwrite.getAllow().add(CHANNEL_CHAT_READ);

        assertDenied(channel, CHANNEL_CHAT_WRITE);
        assertAllowed(channel, CHANNEL_CHAT_READ);
        assertAllowed(channel, CHANNEL_INTERACT_JOIN);
    }

    @Test
    void onlyLeavesCanBeChecked() {
        allow(null, null, CHANNEL);

        assertThrows(IllegalArgumentException.class, () -> check(user, channel, CHANNEL_CHAT));
        assertThrows(IllegalArgumentException.class, () -> check(user, channel, CHANNEL));
    }

    @Test
    void channelNeedsItsSection() {
        allow(null, null, CHANNEL);

        assertThrows(IllegalStateException.class,
                () -> permissionService.verifyAccess(user, server, null, channel, CHANNEL_CHAT_READ));
        assertThrows(IllegalStateException.class,
                () -> permissionService.verifyAccess(user, server, otherSection, channel, CHANNEL_CHAT_READ));
    }

    /*
        Prechecks
     */

    @Test
    void precheckIsRequired() {
        allow(null, null, CHANNEL_CHAT_WRITE);

        var exception = assertThrows(PermissionDeniedException.class, () -> check(user, channel, CHANNEL_CHAT_WRITE));
        assertEquals(CHANNEL_VIEW, exception.getPermission(), "the precheck is reported");

        allow(null, null, CHANNEL_VIEW);
        assertAllowed(channel, CHANNEL_CHAT_WRITE);
    }

    @Test
    void hiddenChannelDeniesEverythingInIt() {
        allow(null, null, CHANNEL);
        deny(channel, null, CHANNEL_VIEW);

        var exception = assertThrows(PermissionDeniedException.class, () -> check(user, channel, CHANNEL_CHAT_READ));
        assertEquals(CHANNEL_VIEW, exception.getPermission());
        assertAllowed(neighbour, CHANNEL_CHAT_READ);
    }

    /*
        Scopes: server → section tags → section → channel tags → channel, later wins
     */

    @Test
    void sectionBeatsServer() {
        allow(null, null, CHANNEL);
        deny(section, null, CHANNEL_CHAT_WRITE);

        assertDenied(channel, CHANNEL_CHAT_WRITE);
        assertDenied(neighbour, CHANNEL_CHAT_WRITE);
        assertAllowed(foreign, CHANNEL_CHAT_WRITE);
    }

    @Test
    void channelBeatsSection() {
        allow(null, null, CHANNEL_VIEW);
        deny(section, null, CHANNEL_CHAT_WRITE);
        allow(channel, null, CHANNEL_CHAT_WRITE);

        assertAllowed(channel, CHANNEL_CHAT_WRITE);
        assertDenied(neighbour, CHANNEL_CHAT_WRITE);
    }

    @Test
    void sectionCheckIgnoresChannelOverwrites() {
        allow(null, null, SECTION_EDIT);
        deny(channel, null, CHANNEL_VIEW);
        deny(otherSection, null, SECTION_EDIT);

        assertAllowedInSection(section, SECTION_EDIT);
        assertDeniedInSection(otherSection, SECTION_EDIT);
    }

    @Test
    void sectionTagAppliesToAllChannelsOfTheSection() {
        var tag = tag("archived");
        section.getTags().add(tag);
        allow(null, null, CHANNEL);
        deny(tag, null, CHANNEL_CHAT_WRITE);

        assertDenied(channel, CHANNEL_CHAT_WRITE);
        assertDenied(neighbour, CHANNEL_CHAT_WRITE);
        assertAllowed(foreign, CHANNEL_CHAT_WRITE);
        assertAllowed(channel, CHANNEL_CHAT_READ);
    }

    @Test
    void sectionBeatsSectionTag() {
        var tag = tag("archived");
        section.getTags().add(tag);
        allow(null, null, CHANNEL_VIEW);
        deny(tag, null, CHANNEL_CHAT_WRITE);
        allow(section, null, CHANNEL_CHAT_WRITE);

        assertAllowed(channel, CHANNEL_CHAT_WRITE);
    }

    @Test
    void channelTagBeatsSection() {
        var tag = tag("read-only");
        channel.getTags().add(tag);
        allow(null, null, CHANNEL_VIEW);
        allow(section, null, CHANNEL_CHAT_WRITE);
        deny(tag, null, CHANNEL_CHAT_WRITE);

        assertDenied(channel, CHANNEL_CHAT_WRITE);
        assertAllowed(neighbour, CHANNEL_CHAT_WRITE);
    }

    @Test
    void channelBeatsChannelTag() {
        var tag = tag("read-only");
        channel.getTags().add(tag);
        allow(null, null, CHANNEL_VIEW);
        deny(tag, null, CHANNEL_CHAT_WRITE);
        allow(channel, null, CHANNEL_CHAT_WRITE);

        assertAllowed(channel, CHANNEL_CHAT_WRITE);
    }

    @Test
    void tagOnSectionAndChannelCountsAsChannelTag() {
        var tag = tag("nsfw");
        section.getTags().add(tag);
        channel.getTags().add(tag);
        allow(null, null, CHANNEL_VIEW);
        deny(tag, null, CHANNEL_CHAT_WRITE);
        allow(section, null, CHANNEL_CHAT_WRITE);

        assertDenied(channel, CHANNEL_CHAT_WRITE);
        assertAllowed(neighbour, CHANNEL_CHAT_WRITE);
    }

    @Test
    void tagOfOtherSectionDoesNotApply() {
        var tag = tag("archived");
        otherSection.getTags().add(tag);
        allow(null, null, CHANNEL);
        deny(tag, null, CHANNEL_CHAT_WRITE);

        assertAllowed(channel, CHANNEL_CHAT_WRITE);
        assertDenied(foreign, CHANNEL_CHAT_WRITE);
    }

    /*
        Subjects: @everyone → group → user within a scope, later wins
     */

    @Test
    void groupBeatsEveryoneInTheSameScope() {
        allow(null, null, CHANNEL_VIEW);
        deny(channel, null, CHANNEL_CHAT_WRITE);
        allow(channel, members, CHANNEL_CHAT_WRITE);

        assertAllowed(channel, CHANNEL_CHAT_WRITE);
        assertDenied(outsider(), channel, CHANNEL_CHAT_WRITE);
    }

    @Test
    void userBeatsGroupInTheSameScope() {
        allow(null, null, CHANNEL_VIEW);
        allow(channel, members, CHANNEL_CHAT_WRITE);
        deny(channel, user, CHANNEL_CHAT_WRITE);

        assertDenied(channel, CHANNEL_CHAT_WRITE);
        var otherMember = outsider();
        otherMember.getGroups().add(members);
        assertAllowed(otherMember, channel, CHANNEL_CHAT_WRITE);
    }

    @Test
    void scopeBeatsSubject() {
        allow(null, null, CHANNEL_VIEW);
        allow(null, user, CHANNEL_CHAT_WRITE);
        deny(channel, null, CHANNEL_CHAT_WRITE);

        assertDenied(channel, CHANNEL_CHAT_WRITE);
        assertAllowed(neighbour, CHANNEL_CHAT_WRITE);
    }

    @Test
    void allowWinsBetweenGroupsOfTheSameStep() {
        user.getGroups().add(mods);
        allow(null, null, CHANNEL_VIEW);
        deny(channel, members, CHANNEL_CHAT_WRITE);
        allow(channel, mods, CHANNEL_CHAT_WRITE);
        assertAllowed(channel, CHANNEL_CHAT_WRITE);

        // the order the overwrites come from the database must not matter
        overwrites.addFirst(overwrites.removeLast());
        assertAllowed(channel, CHANNEL_CHAT_WRITE);
    }

    @Test
    void denyOfALaterStepBeatsAllowOfAnEarlierStep() {
        user.getGroups().add(mods);
        allow(null, null, CHANNEL_VIEW);
        allow(section, mods, CHANNEL_CHAT_WRITE);
        deny(channel, members, CHANNEL_CHAT_WRITE);

        assertDenied(channel, CHANNEL_CHAT_WRITE);
    }

    @Test
    void overwritesOfOtherGroupsAndUsersDoNotApply() {
        allow(null, mods, CHANNEL);
        allow(null, outsider(), CHANNEL);

        assertDenied(channel, CHANNEL_CHAT_READ);
    }

    /*
        Administrator, bans and pending users
     */

    @Test
    void administratorSkipsEverything() {
        allow(null, members, ADMINISTRATOR);
        deny(null, user, CHANNEL, SERVER);
        deny(channel, user, CHANNEL_VIEW);

        assertAllowed(channel, CHANNEL_CHAT_WRITE);
        assertAllowedOnServer(SERVER_MANAGE_NAME);
        assertAllowedOnServer(USER_BAN_PERMANENT);
    }

    @Test
    void administratorOnlyCountsServerWideForGroupsAndUsers() {
        allow(null, null, ADMINISTRATOR);
        allow(section, members, ADMINISTRATOR);

        assertDeniedOnServer(SERVER_MANAGE_NAME);
        assertDenied(channel, CHANNEL_CHAT_READ);
    }

    @Test
    void bannedUserIsDeniedEvenAsAdministrator() {
        allow(null, members, ADMINISTRATOR);
        user.setBan(TestService.ban("test"));

        assertDenied(channel, CHANNEL_CHAT_READ);
        assertDeniedOnServer(SELF_AVATAR);
    }

    @Test
    void pendingUserIsDeniedEvenAsAdministrator() {
        allow(null, members, ADMINISTRATOR);
        user.setPendingAccess(true);

        assertDenied(channel, CHANNEL_CHAT_READ);
    }

    /*
        Limits
     */

    @Test
    void limitDefaultsIfNotSet() {
        allow(null, null, CHANNEL);

        assertEquals(DEFAULT_UPLOAD, uploadLimit(channel));
    }

    @Test
    void latestStepSetsTheLimit() {
        limit(null, null, 5_000);
        limit(channel, null, 50);

        assertEquals(50, uploadLimit(channel));
        assertEquals(5_000, uploadLimit(neighbour));
    }

    @Test
    void latestStepSetsTheLimitEvenIfLower() {
        limit(channel, null, 2_000);
        limit(channel, user, 10);

        assertEquals(10, uploadLimit(channel));
    }

    @Test
    void highestLimitWinsWithinAStep() {
        user.getGroups().add(mods);
        limit(channel, members, 300);
        limit(channel, mods, 700);
        limit(section, mods, 9_000);

        assertEquals(700, uploadLimit(channel));
    }

    @Test
    void limitIsCappedAtMax() {
        limit(null, null, MAX_UPLOAD * 10);

        assertEquals(MAX_UPLOAD, uploadLimit(channel));
    }

    @Test
    void administratorGetsMaxLimit() {
        allow(null, members, ADMINISTRATOR);
        limit(channel, user, 10);

        assertEquals(MAX_UPLOAD, uploadLimit(channel));
    }

    @Test
    void limitsOfOthersDoNotApply() {
        limit(null, mods, 5_000);
        limit(foreign, null, 5_000);

        assertEquals(DEFAULT_UPLOAD, uploadLimit(channel));
    }

    /*
        Entry points for web clients and controllers
     */

    @Test
    void clientCheckLoadsTheUserFresh() {
        allow(null, null, CHANNEL);
        var client = client(user.getId());
        var stored = outsider();
        stored.setId(user.getId());
        stored.setBan(TestService.ban("banned after connecting"));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(stored));

        assertThrows(PermissionDeniedException.class,
                () -> permissionService.checkClientAccess(client, channel, CHANNEL_INTERACT_JOIN));
    }

    @Test
    void clientCheckUsesTheChannelsSection() {
        allow(null, null, CHANNEL);
        deny(otherSection, null, CHANNEL_INTERACT_JOIN);
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        var client = client(user.getId());

        assertDoesNotThrow(() -> permissionService.checkClientAccess(client, channel, CHANNEL_INTERACT_JOIN));
        assertThrows(PermissionDeniedException.class,
                () -> permissionService.checkClientAccess(client, foreign, CHANNEL_INTERACT_JOIN));
    }

    @Test
    void clientCheckWithoutChannelUsesTheServer() {
        allow(null, null, SELF_AVATAR);
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(serverRepository.findAll()).thenReturn(List.of(server));

        assertDoesNotThrow(() -> permissionService.checkClientAccess(client(user.getId()), null, SELF_AVATAR));
    }

    @Test
    void clientOfDeletedUserIsDenied() {
        allow(null, null, CHANNEL);
        when(userRepository.findById("gone")).thenReturn(Optional.empty());

        assertThrows(PermissionDeniedException.class,
                () -> permissionService.checkClientAccess(client("gone"), channel, CHANNEL_INTERACT_JOIN));
    }

    @Test
    void controllerCheckNeedsAuthentication() {
        SecurityContextHolder.clearContext();

        assertThrows(PermissionDeniedException.class,
                () -> permissionService.checkControllerAccess(channel, CHANNEL_CHAT_READ));
    }

    @Test
    void controllerCheckUsesTheAuthenticatedUser() {
        allow(null, members, SERVER_MANAGE_NAME);
        when(serverRepository.findAll()).thenReturn(List.of(server));

        authenticate(user);
        assertDoesNotThrow(() -> permissionService.checkControllerAccess(null, SERVER_MANAGE_NAME));

        authenticate(outsider());
        assertThrows(PermissionDeniedException.class,
                () -> permissionService.checkControllerAccess(null, SERVER_MANAGE_NAME));
    }

    @Test
    void controllerCheckUsesTheServerOfTheChannel() {
        allow(null, null, CHANNEL);
        authenticate(user);

        assertDoesNotThrow(() -> permissionService.checkControllerAccess(channel, CHANNEL_CHAT_READ));
        verifyNoInteractions(serverRepository);
    }

    /*
        Super user mode
     */

    @Test
    void superUserIsAllowedEverything() {
        ReflectionTestUtils.setField(permissionService, "superUserId", user.getId());
        user.setBan(TestService.ban("test"));

        assertAllowed(channel, CHANNEL_CHAT_WRITE);
        assertAllowedOnServer(SERVER_MANAGE_NAME);
        assertTrue(permissionService.hasAccess(user, overwrites, section, channel, CHANNEL_CHAT_WRITE));
        assertEquals(MAX_UPLOAD, uploadLimit(channel));
    }

    @Test
    void otherUsersAreDeniedEverythingInSuperUserMode() {
        ReflectionTestUtils.setField(permissionService, "superUserId", "someone else");
        allow(null, members, ADMINISTRATOR);

        assertDenied(channel, CHANNEL_CHAT_READ);
        assertDeniedOnServer(SELF_AVATAR);
        assertFalse(permissionService.hasAccess(user, overwrites, section, channel, CHANNEL_CHAT_READ));
        assertEquals(0, uploadLimit(channel));
    }

    @Test
    void onlySuperUserCanLogin() {
        assertTrue(permissionService.canLogin(user.getId()));

        ReflectionTestUtils.setField(permissionService, "superUserId", user.getId());
        assertTrue(permissionService.canLogin(user.getId()));
        assertFalse(permissionService.canLogin("someone else"));
    }

    @Test
    void blankSuperUserIdDisablesSuperUserMode() {
        ReflectionTestUtils.setField(permissionService, "superUserId", " ");

        assertTrue(permissionService.canLogin("anyone"));
        assertDenied(channel, CHANNEL_CHAT_READ);
    }

    /*
        Helpers
     */

    private void assertAllowed(Channel channel, Permission permission) {
        assertAllowed(user, channel, permission);
    }

    private void assertAllowed(User user, Channel channel, Permission permission) {
        assertDoesNotThrow(() -> check(user, channel, permission), permission + " in " + channel.getName());
    }

    private void assertDenied(Channel channel, Permission permission) {
        assertDenied(user, channel, permission);
    }

    private void assertDenied(User user, Channel channel, Permission permission) {
        assertThrows(PermissionDeniedException.class, () -> check(user, channel, permission),
                permission + " in " + channel.getName());
    }

    private void assertAllowedInSection(Section section, Permission permission) {
        assertDoesNotThrow(() -> permissionService.verifyAccess(user, server, section, null, permission),
                permission + " in " + section.getName());
    }

    private void assertDeniedInSection(Section section, Permission permission) {
        assertThrows(PermissionDeniedException.class,
                () -> permissionService.verifyAccess(user, server, section, null, permission),
                permission + " in " + section.getName());
    }

    private void assertAllowedOnServer(Permission permission) {
        assertDoesNotThrow(() -> permissionService.verifyAccess(user, server, null, null, permission), permission.name());
    }

    private void assertDeniedOnServer(Permission permission) {
        assertThrows(PermissionDeniedException.class,
                () -> permissionService.verifyAccess(user, server, null, null, permission), permission.name());
    }

    private void check(User user, Channel channel, Permission permission) {
        permissionService.verifyAccess(user, server, channel.getSection(), channel, permission);
    }

    private long uploadLimit(Channel channel) {
        return permissionService.resolveLimit(user, server, channel.getSection(), channel, ResourceLimit.UPLOAD_MAX_BYTES);
    }

    private void allow(@Nullable Object scope, @Nullable Object subject, Permission... permissions) {
        overwrite(scope, subject).getAllow().addAll(List.of(permissions));
    }

    private void deny(@Nullable Object scope, @Nullable Object subject, Permission... permissions) {
        overwrite(scope, subject).getDeny().addAll(List.of(permissions));
    }

    private void limit(@Nullable Object scope, @Nullable Object subject, long uploadMaxBytes) {
        overwrite(scope, subject).getLimits().putAll(Map.of(ResourceLimit.UPLOAD_MAX_BYTES, uploadMaxBytes));
    }

    /**
     * @param scope   null for server wide, otherwise a section, tag or channel
     * @param subject null for @everyone, otherwise a group or user
     */
    private PermissionOverwrite overwrite(@Nullable Object scope, @Nullable Object subject) {
        var overwrite = new PermissionOverwrite();
        overwrite.setId(UUID.randomUUID());
        overwrite.setServer(server);
        switch (scope) {
            case null -> overwrite.setScope(PermissionScope.SERVER);
            case Section s -> {
                overwrite.setScope(PermissionScope.SECTION);
                overwrite.setSection(s);
            }
            case Tag t -> {
                overwrite.setScope(PermissionScope.TAG);
                overwrite.getTags().add(t);
            }
            case Channel c -> {
                overwrite.setScope(PermissionScope.CHANNEL);
                overwrite.setChannel(c);
            }
            default -> throw new IllegalArgumentException("not a scope: " + scope);
        }
        switch (subject) {
            case null -> overwrite.setSubject(PermissionSubject.EVERYONE);
            case Group g -> {
                overwrite.setSubject(PermissionSubject.GROUP);
                overwrite.setGroup(g);
            }
            case User u -> {
                overwrite.setSubject(PermissionSubject.USER);
                overwrite.setUser(u);
            }
            default -> throw new IllegalArgumentException("not a subject: " + subject);
        }
        overwrites.add(overwrite);
        return overwrite;
    }

    private Section section(String name) {
        var section = new Section();
        section.setId(UUID.randomUUID());
        section.setName(name);
        section.setServer(server);
        return section;
    }

    private static Channel channel(String name, Section section) {
        var channel = new Channel();
        channel.setId(UUID.randomUUID());
        channel.setName(name);
        channel.setSection(section);
        section.getChannels().add(channel);
        return channel;
    }

    private Group group(String name) {
        var group = new Group();
        group.setId(UUID.randomUUID());
        group.setName(name);
        server.getGroups().add(group);
        return group;
    }

    private static Tag tag(String name) {
        var tag = new Tag();
        tag.setId(UUID.randomUUID());
        tag.setName(name);
        return tag;
    }

    /**
     * A user in no group
     */
    private static User outsider() {
        var outsider = new User();
        outsider.setId("outsider-" + UUID.randomUUID());
        return outsider;
    }

    private static WebClient client(String userId) {
        return new WebClient(null, null, userId);
    }

    private static void authenticate(User user) {
        var authentication = new UsernamePasswordAuthenticationToken(new SecurityConfig.AuthenticatedUser(user), null, List.of());
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }
}
