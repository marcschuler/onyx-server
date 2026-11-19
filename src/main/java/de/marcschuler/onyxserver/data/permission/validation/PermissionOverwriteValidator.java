package de.marcschuler.onyxserver.data.permission.validation;

import de.marcschuler.onyxserver.data.Server;
import de.marcschuler.onyxserver.data.permission.Permission;
import de.marcschuler.onyxserver.data.permission.PermissionOverwrite;
import de.marcschuler.onyxserver.data.permission.PermissionScope;
import de.marcschuler.onyxserver.data.permission.PermissionSubject;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.EnumSet;
import java.util.stream.Collectors;

/**

 * Null fields are treated as valid here and left to {@code @NotNull}
 */
public class PermissionOverwriteValidator implements ConstraintValidator<ValidPermissionOverwrite, PermissionOverwrite> {

    @Override
    public boolean isValid(PermissionOverwrite overwrite, ConstraintValidatorContext context) {
        if (overwrite == null)
            return true;

        context.disableDefaultConstraintViolation();

        var valid = true;
        valid &= checkScopeTarget(overwrite, context);
        valid &= checkSubjectTarget(overwrite, context);
        valid &= checkTargetsBelongToServer(overwrite, context);
        valid &= checkNotEmpty(overwrite, context);
        valid &= checkAllowDenyDisjoint(overwrite, context);
        valid &= checkLevels(overwrite, context);
        valid &= checkAdministrator(overwrite, context);
        valid &= checkLimits(overwrite, context);
        return valid;
    }

    /**
     * Exactly the target matching the scope is set:
     * SERVER → none, SECTION → section, TAG → at least one tag, CHANNEL → channel.
     */
    private boolean checkScopeTarget(PermissionOverwrite overwrite, ConstraintValidatorContext context) {
        if (overwrite.getScope() == null)
            return true;

        var hasSection = overwrite.getSection() != null;
        var hasTags = overwrite.getTags() != null && !overwrite.getTags().isEmpty();
        var hasChannel = overwrite.getChannel() != null;

        var matches = switch (overwrite.getScope()) {
            case SERVER -> !hasSection && !hasTags && !hasChannel;
            case SECTION -> hasSection && !hasTags && !hasChannel;
            case TAG -> !hasSection && hasTags && !hasChannel;
            case CHANNEL -> !hasSection && !hasTags && hasChannel;
        };
        return matches || violation(context, "scope",
                "scope " + overwrite.getScope() + " requires exactly its own target to be set");
    }

    /**
     * Exactly the subject matching the subject type is set:
     * EVERYONE → none, GROUP → group, USER → user.
     */
    private boolean checkSubjectTarget(PermissionOverwrite overwrite, ConstraintValidatorContext context) {
        if (overwrite.getSubject() == null)
            return true;

        var hasGroup = overwrite.getGroup() != null;
        var hasUser = overwrite.getUser() != null;

        var matches = switch (overwrite.getSubject()) {
            case EVERYONE -> !hasGroup && !hasUser;
            case GROUP -> hasGroup && !hasUser;
            case USER -> !hasGroup && hasUser;
        };
        return matches || violation(context, "subject",
                "subject " + overwrite.getSubject() + " requires exactly its own target to be set");
    }

    /**
     * The section, channel and group belong to the overwrite's server.
     * Tags are global and are not checked.
     */
    private boolean checkTargetsBelongToServer(PermissionOverwrite overwrite, ConstraintValidatorContext context) {
        var server = overwrite.getServer();
        if (server == null || server.getId() == null)
            return true;

        var valid = true;

        var section = overwrite.getSection();
        if (section != null && !belongsTo(section.getServer(), server))
            valid = violation(context, "section", "section does not belong to the server");

        var channel = overwrite.getChannel();
        if (channel != null && channel.getSection() != null && !belongsTo(channel.getSection().getServer(), server))
            valid = violation(context, "channel", "channel does not belong to the server");

        var group = overwrite.getGroup();
        if (group != null && group.getId() != null && server.getGroups() != null
                && server.getGroups().stream().noneMatch(g -> group.getId().equals(g.getId())))
            valid = violation(context, "group", "group does not belong to the server");

        return valid;
    }

    /**
     * True if the target's server is the given server, or unknown (not set yet on a new entity).
     */
    private static boolean belongsTo(@Nullable Server targetServer, Server server) {
        return targetServer == null || targetServer.getId() == null || targetServer.getId().equals(server.getId());
    }

    /**
     * allow, deny and limits are not all empty. An overwrite with nothing in it should be deleted instead.
     */
    private boolean checkNotEmpty(PermissionOverwrite overwrite, ConstraintValidatorContext context) {
        var empty = permissions(overwrite.getAllow()).isEmpty() && permissions(overwrite.getDeny()).isEmpty()
                && (overwrite.getLimits() == null || overwrite.getLimits().isEmpty());
        return !empty || violation(context, "allow", "overwrite sets nothing, delete it instead");
    }

    /**
     * No permission is in both allow and deny.
     * A parent in one list and a child in the other is fine (the most specific entry wins).
     */
    private boolean checkAllowDenyDisjoint(PermissionOverwrite overwrite, ConstraintValidatorContext context) {
        var overlap = permissions(overwrite.getAllow());
        overlap.retainAll(permissions(overwrite.getDeny()));
        return overlap.isEmpty() || violation(context, "deny",
                "permissions are both allowed and denied: " + overlap);
    }

    /**
     * Every permission's root is allowed in the scope ({@link de.marcschuler.onyxserver.data.permission.PermissionScope#getPermissions()}):
     * SERVER → all levels, SECTION and TAG → SECTION and CHANNEL, CHANNEL → CHANNEL.
     * A root permission (e.g. CHANNEL) is its own root.
     */
    private boolean checkLevels(PermissionOverwrite overwrite, ConstraintValidatorContext context) {
        var scope = overwrite.getScope();
        if (scope == null)
            return true;

        var valid = true;
        valid &= checkLevels(scope, overwrite.getAllow(), "allow", context);
        valid &= checkLevels(scope, overwrite.getDeny(), "deny", context);
        return valid;
    }

    private boolean checkLevels(PermissionScope scope, @Nullable Collection<Permission> list, String property,
                                ConstraintValidatorContext context) {
        var notAllowed = permissions(list).stream()
                // ADMINISTRATOR has its own rule, see checkAdministrator
                .filter(permission -> permission != Permission.ADMINISTRATOR)
                .filter(permission -> !scope.getPermissions().contains(rootOf(permission)))
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(Permission.class)));
        return notAllowed.isEmpty() || violation(context, property,
                "permissions not allowed in scope " + scope + ": " + notAllowed);
    }

    /**
     * The top-level element; a root permission (e.g. CHANNEL) is its own root.
     */
    private static Permission rootOf(Permission permission) {
        var root = permission.getRoot();
        return root != null ? root : permission;
    }

    /**
     * ADMINISTRATOR only in allow, only in SERVER scope, only for a GROUP or USER (never EVERYONE).
     */
    private boolean checkAdministrator(PermissionOverwrite overwrite, ConstraintValidatorContext context) {
        var valid = true;

        if (permissions(overwrite.getDeny()).contains(Permission.ADMINISTRATOR))
            valid = violation(context, "deny", "ADMINISTRATOR cannot be denied");

        if (permissions(overwrite.getAllow()).contains(Permission.ADMINISTRATOR)) {
            if (overwrite.getScope() != null && overwrite.getScope() != PermissionScope.SERVER)
                valid = violation(context, "allow", "ADMINISTRATOR is only allowed in scope SERVER");
            if (overwrite.getSubject() == PermissionSubject.EVERYONE)
                valid = violation(context, "allow", "ADMINISTRATOR cannot be granted to everyone");
        }

        return valid;
    }

    /**
     * Every limit has a value of at least 0, and its level is allowed in the scope (same rule as permissions).
     * Values above the hard cap are allowed here (this validator can't read the configuration);
     * they are capped when the limit is resolved.
     */
    private boolean checkLimits(PermissionOverwrite overwrite, ConstraintValidatorContext context) {
        if (overwrite.getLimits() == null)
            return true;

        var valid = true;
        var scope = overwrite.getScope();
        for (var entry : overwrite.getLimits().entrySet()) {
            var limit = entry.getKey();
            var value = entry.getValue();
            if (limit == null)
                valid = violation(context, "limits", "limit type must not be null");
            else if (value == null || value < 0)
                valid = violation(context, "limits", "limit " + limit + " must be 0 or more");
            if (limit != null && scope != null && !scope.getPermissions().contains(limit.getLevel()))
                valid = violation(context, "limits", "limit " + limit + " is not allowed in scope " + scope);
        }
        return valid;
    }

    /**
     * A null-safe, modifiable copy without duplicates.
     */
    private static EnumSet<Permission> permissions(@Nullable Collection<Permission> list) {
        return list == null || list.isEmpty() ? EnumSet.noneOf(Permission.class) : EnumSet.copyOf(list);
    }

    /**
     * Adds a violation on a property and returns false, so checks can end with {@code return ok || violation(...)}.
     * Messages are templates: only put fixed text and enum names in, never user input.
     */
    private static boolean violation(ConstraintValidatorContext context, String property, String message) {
        context.buildConstraintViolationWithTemplate(message)
                .addPropertyNode(property)
                .addConstraintViolation();
        return false;
    }
}
