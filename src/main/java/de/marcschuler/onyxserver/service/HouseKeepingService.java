package de.marcschuler.onyxserver.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;

/**
 * Periodic cleanup tasks
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class HouseKeepingService {

    private final FileService fileService;

    /**
     * Files that are not used anywhere are deleted once they are older than this,
     * e.g. uploads that were never sent or the old avatar after a new one was set
     */
    @Value("${onyx.housekeeping.unused-files-after}")
    private Duration unusedFilesAfter;

    @Scheduled(fixedRateString = "${onyx.housekeeping.interval}", initialDelayString = "${onyx.housekeeping.interval}")
    public void deleteUnusedFiles() {
        var deleted = fileService.deleteUnusedFiles(Instant.now().minus(unusedFilesAfter));
        if (deleted > 0)
            log.info("Housekeeping deleted {} unused files", deleted);
    }
}
