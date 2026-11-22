package de.marcschuler.onyxserver.data.permission;

import de.marcschuler.onyxserver.data.*;
import de.marcschuler.onyxserver.data.permission.validation.ValidPermissionOverwrite;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.MapKeyJdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Entity
@Data
@ValidPermissionOverwrite
public class PermissionOverwrite implements Comparable<PermissionOverwrite> {

    @Id
    @GeneratedValue
    private UUID id;

    @NotNull
    @ManyToOne(optional = false)
    private Server server;

    //depending on scope only one value should be set (excluding server)
    @NotNull
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private PermissionScope scope;
    @ManyToOne
    private Section section;
    @ManyToMany(fetch = FetchType.EAGER)
    private List<Tag> tags = new ArrayList<>();
    @ManyToOne
    private Channel channel;

    //depending on subject only one value should be set (excluding everyone)
    @NotNull
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private PermissionSubject subject;
    @ManyToOne
    private Group group;
    @ManyToOne
    private User user;

    // stored by name as plain VARCHAR (not a database enum type): adding, inserting or reordering
    // enum constants must not need a migration
    @ElementCollection(fetch = FetchType.EAGER)
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @CollectionTable(name = "PERMISSION_OVERWRITE_ALLOW", joinColumns = @JoinColumn(name = "PERMISSION_OVERWRITE_ID"))
    @Column(name = "PERMISSION", nullable = false, length = 64)
    private Set<Permission> allow = new HashSet<>();

    @ElementCollection(fetch = FetchType.EAGER)
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @CollectionTable(name = "PERMISSION_OVERWRITE_DENY", joinColumns = @JoinColumn(name = "PERMISSION_OVERWRITE_ID"))
    @Column(name = "PERMISSION", nullable = false, length = 64)
    private Set<Permission> deny = new HashSet<>();

    // numeric values like the maximum upload size, see Limit
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "PERMISSION_OVERWRITE_LIMIT", joinColumns = @JoinColumn(name = "PERMISSION_OVERWRITE_ID"))
    @MapKeyEnumerated(EnumType.STRING)
    @MapKeyJdbcTypeCode(SqlTypes.VARCHAR)
    @MapKeyColumn(name = "LIMIT_TYPE", length = 64) // LIMIT is a reserved SQL word
    @Column(name = "LIMIT_VALUE", nullable = false)
    private Map<ResourceLimit, Long> limits = new HashMap<>();

    /**
     * Natural order = evaluation order for server and section checks (later wins):
     * server → tags → section → channel, and within each step @everyone → group → user.
     * <p>
     * Tag rows sort as section tags here. For channel checks use {@link #evaluationOrder(Channel)},
     * which moves tags carried by the channel behind the section overwrite.
     * <p>
     * Rows of the same step compare as 0 (their order doesn't matter), so this is not consistent with equals.
     */
    @Override
    public int compareTo(PermissionOverwrite other) {
        return evaluationOrder(null).compare(this, other);
    }

    /**
     * Evaluation order for a check against {@code channel} (null for server and section checks).
     * A tag carried by the channel is applied at the channel tag step, even if the section carries it too:
     * applying it again later gives the same result as applying it only there.
     */
    public static Comparator<PermissionOverwrite> evaluationOrder(@Nullable Channel channel) {
        return Comparator.comparingInt((PermissionOverwrite overwrite) -> overwrite.scopeStep(channel))
                .thenComparing(PermissionOverwrite::getSubject);
    }

    private int scopeStep(@Nullable Channel channel) {
        return switch (scope) {
            case SERVER -> 0;
            case TAG -> isOnChannel(channel) ? 3 : 1;
            case SECTION -> 2;
            case CHANNEL -> 4;
        };
    }

    private boolean isOnChannel(@Nullable Channel channel) {
        return channel != null && channel.getTags() != null && tags != null
                && !Collections.disjoint(channel.getTags(), tags);
    }
}
