package de.marcschuler.onyxserver.error.webclient;

import de.marcschuler.onyxserver.data.permission.Permission;
import lombok.Getter;

public class PermissionDeniedException extends RuntimeException {

    @Getter
    private final Permission permission;

    public PermissionDeniedException(String message, Permission permission) {
        super(message);
        this.permission = permission;
    }

    public PermissionDeniedException(String message, Permission permission, Throwable cause) {
        super(message, cause);
        this.permission = permission;
    }
}
