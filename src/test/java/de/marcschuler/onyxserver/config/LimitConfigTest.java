package de.marcschuler.onyxserver.config;

import de.marcschuler.onyxserver.data.permission.ResourceLimit;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LimitConfigTest {

    @Test
    void validConfig() {
        var config = complete();

        assertDoesNotThrow(config::verify);
        assertEquals(10, config.defaultValue(ResourceLimit.UPLOAD_MAX_BYTES));
        assertEquals(100, config.max(ResourceLimit.UPLOAD_MAX_BYTES));
    }

    @Test
    void everyLimitNeedsADefault() {
        var config = complete();
        config.getDefaults().remove(ResourceLimit.STORAGE_QUOTA_BYTES);

        assertThrows(IllegalStateException.class, config::verify);
    }

    @Test
    void everyLimitNeedsAMax() {
        var config = complete();
        config.getMax().remove(ResourceLimit.BAN_TEMPORARY_MAX_SECONDS);

        assertThrows(IllegalStateException.class, config::verify);
    }

    @Test
    void defaultMustBeWithinZeroAndMax() {
        var config = complete();
        config.getDefaults().put(ResourceLimit.UPLOAD_MAX_BYTES, 101L);
        assertThrows(IllegalStateException.class, config::verify);

        config.getDefaults().put(ResourceLimit.UPLOAD_MAX_BYTES, -1L);
        assertThrows(IllegalStateException.class, config::verify);
    }

    private static LimitConfig complete() {
        var config = new LimitConfig();
        for (var limit : ResourceLimit.values()) {
            config.getDefaults().put(limit, 10L);
            config.getMax().put(limit, 100L);
        }
        return config;
    }
}
