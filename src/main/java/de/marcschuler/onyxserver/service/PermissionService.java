package de.marcschuler.onyxserver.service;

import de.marcschuler.onyxserver.config.SecurityConfig;
import de.marcschuler.onyxserver.data.*;
import de.marcschuler.onyxserver.data.permission.PermissionOverwrite;
import de.marcschuler.onyxserver.data.permission.Permission;
import de.marcschuler.onyxserver.data.permission.PermissionScope;
import de.marcschuler.onyxserver.data.permission.PermissionSubject;
import de.marcschuler.onyxserver.error.webclient.PermissionDeniedException;
import de.marcschuler.onyxserver.repository.PermissionOverwriteRepository;
import de.marcschuler.onyxserver.webclient.WebClient;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.function.Predicate;

@Service
@RequiredArgsConstructor
@Slf4j
public class PermissionService {

    private final PermissionOverwriteRepository permissionOverwriteRepository;


    public void verifyAccess(@NotNull User user, @NotNull Server server, @Nullable Section section, @Nullable Channel channel, Permission type) {
        if (channel != null && section == null)
            throw new IllegalStateException("section cannot be null while channel is null");
        if (channel != null && !section.getId().equals(channel.getSection().getId()))
            throw new IllegalStateException("given section does not match for a channel");

        if (user.isBanned()) {
            log.warn("User {} has been banned", user.getUsername());
            throw new PermissionDeniedException("User is banned", null);
        }
        if (user.isPendingAccess()) {
            throw new PermissionDeniedException("User is pending access", null);
        }

        var overwrites = buildOverwriteList(user, server, section, channel);

        // administrators skip everything else, including CHANNEL_VIEW
        if (isAdministrator(overwrites)) {
            log.trace("User {} is administrator, {} granted", user.getUsername(), type);
            return;
        }

        // CHANNEL_VIEW is required for every other channel permission
        if (channel != null && type.getRoot() == Permission.CHANNEL && type != Permission.CHANNEL_VIEW
                && !isAllowed(overwrites, channel, Permission.CHANNEL_VIEW)) {
            log.debug("User {} cannot view channel {}, {} denied", user.getUsername(), channel.getId(), type);
            throw new PermissionDeniedException("Channel is not visible", Permission.CHANNEL_VIEW);
        }

        if (!isAllowed(overwrites, channel, type)) {
            log.debug("User {} denied {} (section {}, channel {})", user.getUsername(), type,
                    section != null ? section.getId() : null, channel != null ? channel.getId() : null);
            throw new PermissionDeniedException("Permission denied", type);
        }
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
     * e.g. deny CHANNEL_MESSAGE_WRITE beats allow CHANNEL in the same overwrite.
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
     * @param user the user
     * @param server the server the user is in
     * @param section a section, if in one
     * @param channel a channel, if in one
     * @return a list of overwrites
     */
    protected List<PermissionOverwrite> buildOverwriteList(User user, @NotNull Server server, @Nullable Section section, @Nullable Channel channel) {
        return permissionOverwriteRepository.findByServerIs(server).stream()
                .filter(filterBySubject(user))
                .filter(filterByScope(section, channel))
                .sorted(PermissionOverwrite.evaluationOrder(channel).reversed())
                .toList();
    }

    /**
     * creates a filter by subject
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
        verifyAccess(principal.user(), section.getServer(), section, channel, type);
    }

    /*
        Check Access for WebClients
     */

    public void checkClientAccess(@NonNull WebClient webClient, @Nullable Channel channel, @NonNull Permission type) {
        checkClientAccess(webClient, channel != null ? channel.getSection() : null, channel, type);
    }

    void checkClientAccess(@NonNull WebClient webClient, @Nullable Section section, @Nullable Channel channel, @NonNull Permission type) {
        if (webClient.getUser() == null)
            throw new PermissionDeniedException("WebClient is not authenticated", type);
        verifyAccess(webClient.getUser(), section.getServer(), section, channel, type);
    }

    private enum OverwriteState {
        ALLOW,
        DENY,
        UNSET
    }

}
