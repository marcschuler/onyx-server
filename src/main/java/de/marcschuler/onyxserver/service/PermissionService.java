package de.marcschuler.onyxserver.service;

import de.marcschuler.onyxserver.config.LimitConfig;
import de.marcschuler.onyxserver.config.SecurityConfig;
import de.marcschuler.onyxserver.data.Channel;
import de.marcschuler.onyxserver.data.Section;
import de.marcschuler.onyxserver.data.Server;
import de.marcschuler.onyxserver.data.User;
import de.marcschuler.onyxserver.data.permission.*;
import de.marcschuler.onyxserver.error.webclient.PermissionDeniedException;
import de.marcschuler.onyxserver.repository.PermissionOverwriteRepository;
import de.marcschuler.onyxserver.repository.ServerRepository;
import de.marcschuler.onyxserver.repository.UserRepository;
import de.marcschuler.onyxserver.webclient.WebClient;
import jakarta.annotation.PostConstruct;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.OptionalLong;
import java.util.function.Predicate;

@Service
@RequiredArgsConstructor
@Slf4j
public class PermissionService {

    private final PermissionOverwriteRepository permissionOverwriteRepository;
    private final LimitConfig limitConfig;
    private final UserRepository userRepository;
    // not ServerService: ServerService → ChatService → FileService → PermissionService would be a dependency cycle
    private final ServerRepository serverRepository;

    /**
     * Super user mode, for regaining access to the server (env var {@code ONYX_SUPERUSER}).
     * When set to a user id, only that user can log in and is allowed everything; every other user is denied everything.
     */
    @Value("${onyx.super-user:}")
    private @Nullable String superUserId;

    @PostConstruct
    void logSuperUserMode() {
        if (isSuperUserMode())
            log.warn("Super user mode is active: only user {} can log in and is allowed everything, all other users are denied", superUserId);
    }

    public boolean isSuperUserMode() {
        return superUserId != null && !superUserId.isBlank();
    }

    /**
     * Whether super user mode is active and the user is the super user. The super user skips all checks, including bans
     */
    public boolean isSuperUser(@NonNull User user) {
        return isSuperUserMode() && superUserId.equals(user.getId());
    }

    /**
     * Whether a user may log in: always, unless super user mode is active and the user is not the super user
     */
    public boolean canLogin(@NonNull String userId) {
        return !isSuperUserMode() || superUserId.equals(userId);
    }

    /**
     * @param type the permission to check. Must be a leaf (the most specific permission for the action)
     * @throws IllegalArgumentException if {@code type} is not a leaf
     */
    public void verifyAccess(@NotNull User user, @NotNull Server server, @Nullable Section section, @Nullable Channel channel, Permission type) {
        if (!type.isLeaf())
            throw new IllegalArgumentException("Only the most specific permission can be checked, " + type + " has children");
        if (channel != null && section == null)
            throw new IllegalStateException("section cannot be null while channel is null");
        if (channel != null && !section.getId().equals(channel.getSection().getId()))
            throw new IllegalStateException("given section does not match for a channel");

        if (isSuperUserMode()) {
            if (isSuperUser(user)) {
                log.trace("User {} is super user, {} granted", user.getUsername(), type);
                return;
            }
            throw new PermissionDeniedException("Server is in super user mode", type);
        }

        if (user.isBanned()) {
            log.warn("User {} has been banned", user.getUsername());
            throw new PermissionDeniedException("User is banned", null);
        }
        if (user.isPendingAccess()) {
            throw new PermissionDeniedException("User is pending access", null);
        }

        var overwrites = buildOverwriteList(user, server, section, channel);

        // administrators skip everything else, including prechecks
        if (isAdministrator(overwrites)) {
            log.trace("User {} is administrator, {} granted", user.getUsername(), type);
            return;
        }

        verifyAllowed(overwrites, user, section, channel, type);
    }

    /**
     * All overwrites of a server, to load them once for many checks with {@link #hasAccess}
     */
    public List<PermissionOverwrite> overwritesOf(@NotNull Server server) {
        return permissionOverwriteRepository.findByServerIs(server);
    }

    /**
     * Like {@link #verifyAccess}, but returns the result instead of throwing, for checking many sections and
     * channels at once (e.g. what a client can see). Banned users and users pending access are denied.
     *
     * @param serverOverwrites all overwrites of the server, see {@link #overwritesOf}
     * @param type             the permission to check. Must be a leaf
     * @throws IllegalArgumentException if {@code type} is not a leaf
     */
    public boolean hasAccess(@NotNull User user, List<PermissionOverwrite> serverOverwrites, @Nullable Section section, @Nullable Channel channel, Permission type) {
        if (!type.isLeaf())
            throw new IllegalArgumentException("Only the most specific permission can be checked, " + type + " has children");
        if (channel != null && section == null)
            throw new IllegalStateException("section cannot be null while channel is null");
        if (isSuperUserMode())
            return isSuperUser(user);
        if (user.isBanned() || user.isPendingAccess())
            return false;

        var overwrites = buildOverwriteList(user, serverOverwrites, section, channel);
        return isAdministrator(overwrites) || isGranted(overwrites, channel, type);
    }

    /**
     * The prechecks of the permission (recursively, see {@link Permission#getPrecheck()}) and the permission itself are allowed
     */
    private boolean isGranted(List<PermissionOverwrite> overwrites, @Nullable Channel channel, Permission type) {
        var precheck = type.getPrecheck();
        return (precheck == null || isGranted(overwrites, channel, precheck)) && isAllowed(overwrites, channel, type);
    }

    /**
     * Checks the prechecks of the permission first (recursively, see {@link Permission#getPrecheck()}), then the permission itself.
     *
     * @throws PermissionDeniedException for the first permission that is not allowed
     */
    private void verifyAllowed(List<PermissionOverwrite> overwrites, User user, @Nullable Section section, @Nullable Channel channel, Permission type) {
        var precheck = type.getPrecheck();
        if (precheck != null)
            verifyAllowed(overwrites, user, section, channel, precheck);

        if (!isAllowed(overwrites, channel, type)) {
            log.debug("User {} denied {} (section {}, channel {})", user.getUsername(), type,
                    section != null ? section.getId() : null, channel != null ? channel.getId() : null);
            throw new PermissionDeniedException("Permission denied", type);
        }
    }

    /**
     * Resolves a limit for a user, e.g. the maximum upload size in a channel.
     * A limit only bounds an action: check the matching permission with {@link #verifyAccess} as well.
     * <ul>
     *     <li>in super user mode the super user gets the hard cap, everyone else 0</li>
     *     <li>administrators get the hard cap</li>
     *     <li>otherwise the latest step that sets the limit decides; within a step the highest value wins</li>
     *     <li>if no step sets it, the configured default applies</li>
     *     <li>the result never exceeds the hard cap</li>
     * </ul>
     */
    public long resolveLimit(@NonNull User user, @NonNull Server server, @Nullable Section section, @Nullable Channel channel, @NonNull ResourceLimit limit) {
        var max = limitConfig.max(limit);
        if (isSuperUserMode())
            return isSuperUser(user) ? max : 0;
        var overwrites = buildOverwriteList(user, server, section, channel);
        if (isAdministrator(overwrites))
            return max;

        var value = findLimit(overwrites, channel, limit).orElse(limitConfig.defaultValue(limit));
        return Math.min(value, max);
    }

    /**
     * The value of the latest step that sets the limit (highest value within that step), if any step sets it.
     *
     * @param overwrites overwrites sorted latest step first (see {@link #buildOverwriteList})
     */
    protected OptionalLong findLimit(List<PermissionOverwrite> overwrites, @Nullable Channel channel, ResourceLimit limit) {
        var order = PermissionOverwrite.evaluationOrder(channel);
        PermissionOverwrite previous = null;
        Long found = null;
        for (var overwrite : overwrites) {
            // a new step started and the previous step set the limit
            if (found != null && order.compare(previous, overwrite) != 0)
                break;
            var value = overwrite.getLimits().get(limit);
            if (value != null && (found == null || value > found))
                found = value;
            previous = overwrite;
        }
        return found != null ? OptionalLong.of(found) : OptionalLong.empty();
    }

    /**
     * ADMINISTRATOR is only valid as an allow in a server-scope overwrite of a group or user.
     * The list is already filtered to the user's own overwrites; scope and subject are checked as a safety net.
     */
    private boolean isAdministrator(List<PermissionOverwrite> overwrites) {
        return overwrites.stream().anyMatch(overwrite -> overwrite.getScope() == PermissionScope.SERVER
                && overwrite.getSubject() != PermissionSubject.EVERYONE
                && overwrite.getAllow().contains(Permission.ADMINISTRATOR));
    }

    /**
     * Evaluates one permission over overwrites sorted latest step first (see {@link #buildOverwriteList}).
     * The latest step that sets the permission decides. Within a step any allow beats a deny.
     * If no step sets it, it is denied.
     *
     * @param channel the channel of the check, needed to tell the steps apart (tags on the channel)
     */
    protected boolean isAllowed(List<PermissionOverwrite> overwrites, @Nullable Channel channel, Permission type) {
        var order = PermissionOverwrite.evaluationOrder(channel);
        PermissionOverwrite previous = null;
        var denied = false;
        for (var overwrite : overwrites) {
            // a new step started: the previous step denied and nothing in it allowed
            if (denied && order.compare(previous, overwrite) != 0)
                return false;
            switch (evaluate(overwrite, type)) {
                case ALLOW -> {
                    return true;
                }
                case DENY -> denied = true;
                case UNSET -> {
                }
            }
            previous = overwrite;
        }
        return false;
    }

    /**
     * State of one overwrite for a permission. The most specific entry wins,
     * e.g. deny CHANNEL_CHAT_WRITE beats allow CHANNEL in the same overwrite.
     */
    private OverwriteState evaluate(PermissionOverwrite overwrite, Permission type) {
        for (var current = type; current != null; current = current.getParent()) {
            if (overwrite.getAllow().contains(current))
                return OverwriteState.ALLOW;
            if (overwrite.getDeny().contains(current))
                return OverwriteState.DENY;
        }
        return OverwriteState.UNSET;
    }

    /**
     * builds a list that is filtered by subject and scope, then sorted.
     * when evaluating one should evaluate the first entries first.
     *
     * @param user    the user
     * @param server  the server the user is in
     * @param section a section, if in one
     * @param channel a channel, if in one
     * @return a list of overwrites
     */
    protected List<PermissionOverwrite> buildOverwriteList(User user, @NotNull Server server, @Nullable Section section, @Nullable Channel channel) {
        return buildOverwriteList(user, overwritesOf(server), section, channel);
    }

    /**
     * @param serverOverwrites all overwrites of the server, see {@link #overwritesOf}
     */
    protected List<PermissionOverwrite> buildOverwriteList(User user, List<PermissionOverwrite> serverOverwrites, @Nullable Section section, @Nullable Channel channel) {
        return serverOverwrites.stream()
                .filter(filterBySubject(user))
                .filter(filterByScope(section, channel))
                .sorted(PermissionOverwrite.evaluationOrder(channel).reversed())
                .toList();
    }

    /**
     * creates a filter by subject
     *
     * @param user the user
     * @return
     */
    protected Predicate<PermissionOverwrite> filterBySubject(User user) {
        return overwrite -> switch (overwrite.getSubject()) {
            case EVERYONE -> true;
            case GROUP -> user.getGroups().stream()
                    .anyMatch(group -> group.getId().equals(overwrite.getGroup().getId()));
            case USER -> overwrite.getUser().getId().equals(user.getId());
        };
    }

    /**
     * filter by scope
     *
     * @param section a section if existing
     * @param channel a channel if existing
     * @return
     */
    protected Predicate<PermissionOverwrite> filterByScope(Section section, Channel channel) {
        return overwrite -> switch (overwrite.getScope()) {
            case SERVER -> true;
            case SECTION -> section != null && overwrite.getSection().getId().equals(section.getId());
            case TAG -> (channel != null && !Collections.disjoint(channel.getTags(), overwrite.getTags())) ||
                    (section != null && !Collections.disjoint(section.getTags(), overwrite.getTags()));
            case CHANNEL -> channel != null && overwrite.getChannel().getId().equals(channel.getId());
        };
    }

    /*
        Check Access for AuthenticatedUsers
     */
    public void checkControllerAccess(@Nullable Channel channel, @NonNull Permission type) {
        checkControllerAccess(channel != null ? channel.getSection() : null, channel, type);
    }

    public void checkControllerAccess(@Nullable Section section, @Nullable Channel channel, @NonNull Permission type) {
        if (SecurityContextHolder.getContext().getAuthentication() == null ||
                SecurityContextHolder.getContext().getAuthentication().getPrincipal() == null)
            throw new PermissionDeniedException("Client is not authenticated", type);

        var principal = (SecurityConfig.AuthenticatedUser) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        verifyAccess(principal.user(), serverOf(section), section, channel, type);
    }

    /*
        Check Access for WebClients
     */

    /**
     * Checks a permission for the user of a client. The user is loaded fresh, so changed groups and bans apply right away.
     *
     * @param channel the channel, loaded by the caller (a client only keeps ids, see {@link WebClient})
     */
    public void checkClientAccess(@NonNull WebClient webClient, @Nullable Section section, @Nullable Channel channel, @NonNull Permission type) {
        var user = userRepository.findById(webClient.getUserId())
                .orElseThrow(() -> new PermissionDeniedException("User does not exist", type));

        verifyAccess(user, serverOf(section), section, channel, type);
    }

    public void checkClientAccess(@NonNull WebClient webClient, @Nullable Channel channel, @NonNull Permission type) {
        var section = channel != null ? channel.getSection() : null;
        checkClientAccess(webClient, section, channel, type);
    }

    /**
     * The server of the section, or the only server for server-level checks
     */
    private Server serverOf(@Nullable Section section) {
        return section != null ? section.getServer() : serverRepository.findAll().getFirst();
    }

    private enum OverwriteState {
        ALLOW,
        DENY,
        UNSET
    }

}
