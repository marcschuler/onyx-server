package de.marcschuler.onyxserver.repository;

import de.marcschuler.onyxserver.data.User;
import de.marcschuler.onyxserver.data.file.File;
import de.marcschuler.onyxserver.data.file.Hash;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface FileRepository extends JpaRepository<File, UUID> {

    /**
     * Files that are not referenced anywhere and were created before the cutoff,
     * e.g. uploads that were never attached or the old avatar after a new one was set.
     * Every place that references files must be listed here, otherwise its files are deleted by the housekeeping.
     */
    @Query("""
            select f from File f
            where f.created < :cutoff
              and not exists (select 1 from FileMessageContent c where c.file = f)
              and not exists (select 1 from SERVER_USERS u where u.avatar = f)
              and not exists (select 1 from Server s where s.icon = f)
            """)
    List<File> findUnused(Instant cutoff);

    /**
     * @return true if any file has the given content
     */
    boolean existsByHash(Hash hash);

    List<File> findByOwner(User owner);

    /**
     * @return the files owned by the server itself
     */
    List<File> findByOwnerIsNull();

    /**
     * Total size of the files a user owns, as counted for the storage quota.
     * Replaced avatars (no longer any user's avatar) don't count: they wait for the housekeeping
     * and must not block uploading a new avatar.
     */
    @Query("""
            select coalesce(sum(f.size), 0) from File f
            where f.owner = :owner
              and (f.scope <> de.marcschuler.onyxserver.data.file.FileScope.USER_AVATAR
                   or exists (select 1 from SERVER_USERS u where u.avatar = f))
            """)
    long totalSizeByOwner(User owner);
}
