package de.marcschuler.onyxserver.data.file;

import com.fasterxml.jackson.annotation.JsonIgnore;
import de.marcschuler.onyxserver.data.Chat;
import de.marcschuler.onyxserver.data.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;
import org.springframework.data.annotation.CreatedDate;

import java.time.Instant;
import java.util.UUID;

/**
 * An entity that represents a file.
 * Once created, the content and metadata of a file can never be edited again.
 * Only its {@link #scope} is set once when the file is attached, see {@link FileScope}.
 * Note that all files with the same hash (eq: same data) can be represented by
 * one physical file in the file system.
 * Not using the hash as ID because with permissions we may not want
 * to show if a file representing a hash already exists with e.q. a different filename
 */
@Entity
@Data
public class File {
    @Id
    @GeneratedValue
    private UUID id;

    @Column(nullable = false,updatable = false) @Size(min = 3)
    private String filename;
    @Column(nullable = false,updatable = false)
    private String contentType;
    @Column(updatable = false)
    @Min(1)
    private long size;

    @Column(nullable = false,updatable = false)
    private Hash hash;

    @Column(nullable = false, updatable = false)
    @CreatedDate
    private Instant created;

    /**
     * The user that owns this file.
     * {@code null} if the file is owned by the server itself (e.g. server icon or server description).
     * Only the owner can see and attach an {@link FileScope#UNATTACHED} file.
     * When attached to a server-managed resource, the server takes over the file, see {@link FileScope#isServerOwned()}
     */
    @ManyToOne
    @JoinColumn(name = "owner_id")
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    @JsonIgnore
    private User owner;

    /**
     * What this file is attached to, decides who can see it.
     * Stored as plain text (not as an H2 enum), so new scopes need no schema change
     */
    @NotNull
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private FileScope scope = FileScope.UNATTACHED;

    /**
     * The chat this file is attached to, only set for {@link FileScope#CHAT}.
     * The file is deleted together with the chat.
     */
    @ManyToOne
    @JoinColumn(name = "chat_id")
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    @JsonIgnore
    private Chat chat;

    /**
     * @return true if the given user owns this file
     */
    public boolean isOwnedBy(@Nullable User user) {
        return user != null && owner != null && owner.getId().equals(user.getId());
    }
}
