package de.marcschuler.onyxserver.data.permission;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Set;

@RequiredArgsConstructor
@Getter
public enum PermissionScope {
    SERVER(Set.of(Permission.SERVER, Permission.SECTION, Permission.CHANNEL, Permission.SELF, Permission.USER)),
    SECTION(Set.of(Permission.SECTION, Permission.CHANNEL)),
    TAG(Set.of(Permission.SECTION, Permission.CHANNEL)),
    CHANNEL(Set.of(Permission.CHANNEL));

    private final Set<Permission> permissions;
}
