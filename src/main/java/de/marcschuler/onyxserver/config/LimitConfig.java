package de.marcschuler.onyxserver.config;

import de.marcschuler.onyxserver.data.permission.ResourceLimit;
import jakarta.annotation.PostConstruct;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.HashMap;
import java.util.Map;

/**
 * Defaults and hard caps for {@link ResourceLimit}s. Every limit needs both values, otherwise the application fails to start.
 */
@ConfigurationProperties("onyx.limits")
@Data
public class LimitConfig {

    /**
     * Used when no permission overwrite sets the limit.
     */
    private Map<ResourceLimit, Long> defaults = new HashMap<>();

    /**
     * Hard cap: no overwrite can go above it. Administrators get this value.
     */
    private Map<ResourceLimit, Long> max = new HashMap<>();

    @PostConstruct
    void verify() {
        for (var limit : ResourceLimit.values()) {
            var defaultValue = defaults.get(limit);
            var maxValue = max.get(limit);
            if (defaultValue == null || maxValue == null)
                throw new IllegalStateException("onyx.limits needs a default and a max value for " + limit);
            if (defaultValue < 0 || defaultValue > maxValue)
                throw new IllegalStateException("onyx.limits default for " + limit + " must be between 0 and its max");
        }
    }

    public long defaultValue(ResourceLimit limit) {
        return defaults.get(limit);
    }

    public long max(ResourceLimit limit) {
        return max.get(limit);
    }
}
