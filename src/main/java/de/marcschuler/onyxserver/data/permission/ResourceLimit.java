package de.marcschuler.onyxserver.data.permission;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * A numeric value set in permission overwrites, e.g. the maximum upload size.
 * A limit only bounds an action, it never grants it: the matching permission is still required.
 * <p>
 * Defaults and hard caps are configured in {@code onyx.limits} ({@link de.marcschuler.onyxserver.config.LimitConfig}).
 * Stored by name: renaming a constant needs a database migration.
 */
@Getter
@RequiredArgsConstructor
public enum ResourceLimit {

    /**
     * Maximum size of one uploaded file.
     */
    UPLOAD_MAX_BYTES(Permission.CHANNEL),

    /**
     * Maximum total size of the files a user owns: attached, unattached and the avatar.
     */
    STORAGE_QUOTA_BYTES(Permission.SELF),

    /**
     * Longest temporary ban a moderator may give. Resolved for the moderator, not for the banned user.
     */
    BAN_TEMPORARY_MAX_SECONDS(Permission.USER);

    /**
     * The level, given as a root permission. Decides in which scopes the limit may be set,
     * the same way a permission's root does (see {@link PermissionScope#getPermissions()}).
     */
    private final Permission level;
}
