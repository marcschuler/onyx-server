package de.marcschuler.onyxserver.dto;

import jakarta.annotation.Nullable;
import jakarta.validation.constraints.Size;
import lombok.Data;
import org.hibernate.validator.constraints.time.DurationMin;

import java.time.Duration;

/**
 * Bans a user
 */
@Data
public class BanRequestDTO {
    /**
     * Shown to the banned user. May be null
     */
    @Nullable
    @Size(max = 1024)
    private String reason;

    /**
     * How long the ban lasts (ISO-8601, e.g. "PT2H" or "P7D"), null for a permanent ban
     */
    @Nullable
    @DurationMin(seconds = 1)
    private Duration duration;
}
