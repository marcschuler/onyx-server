package de.marcschuler.onyxserver.dto.data;

import de.marcschuler.onyxserver.data.permission.Permission;
import de.marcschuler.onyxserver.data.permission.PermissionScope;
import de.marcschuler.onyxserver.data.permission.PermissionSubject;
import de.marcschuler.onyxserver.data.permission.ResourceLimit;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A permission overwrite. Depending on {@link #scope} and {@link #subject} exactly one target is set,
 * see {@link de.marcschuler.onyxserver.data.permission.PermissionOverwrite}.
 */
@NoArgsConstructor
@AllArgsConstructor
@Data
public class PermissionOverwriteDTO {

    @Schema(accessMode = Schema.AccessMode.READ_ONLY)
    private UUID id;

    @NotNull
    private PermissionScope scope;
    @Schema(description = "for scope SECTION")
    private UUID sectionId;
    @Schema(description = "for scope TAG")
    private List<UUID> tagIds = new ArrayList<>();
    @Schema(description = "for scope CHANNEL")
    private UUID channelId;

    @NotNull
    private PermissionSubject subject;
    @Schema(description = "for subject GROUP")
    private UUID groupId;
    @Schema(description = "for subject USER")
    private String userId;

    private Set<Permission> allow = new HashSet<>();
    private Set<Permission> deny = new HashSet<>();
    private Map<ResourceLimit, Long> limits = new HashMap<>();
}
