package de.marcschuler.onyxserver.error;

import de.marcschuler.onyxserver.data.permission.ResourceLimit;
import lombok.Getter;

/**
 * An action exceeds a {@link ResourceLimit} of the user, e.g. an upload is too large.
 */
@Getter
public class ResourceLimitExceededException extends RuntimeException {

    private final ResourceLimit limit;
    private final long max;

    public ResourceLimitExceededException(String message, ResourceLimit limit, long max) {
        super(message);
        this.limit = limit;
        this.max = max;
    }
}
