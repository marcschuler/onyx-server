package de.marcschuler.onyxserver.data.permission;

/**
 * Declaration order is evaluation order within a scope (later wins), used by
 * {@link PermissionOverwrite#evaluationOrder}. Don't reorder.
 */
public enum PermissionSubject {
    EVERYONE,
    GROUP,
    USER;
}
