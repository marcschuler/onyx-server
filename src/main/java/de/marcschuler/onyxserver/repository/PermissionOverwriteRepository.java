package de.marcschuler.onyxserver.repository;

import de.marcschuler.onyxserver.data.Channel;
import de.marcschuler.onyxserver.data.Group;
import de.marcschuler.onyxserver.data.Section;
import de.marcschuler.onyxserver.data.Server;
import de.marcschuler.onyxserver.data.permission.PermissionOverwrite;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface PermissionOverwriteRepository extends JpaRepository<PermissionOverwrite, UUID> {

    List<PermissionOverwrite> findByServerIs(Server server);

    List<PermissionOverwrite> findByServerIsAndChannelIs(Server server, Channel channel);

    List<PermissionOverwrite> findByChannelIs(Channel channel);

    List<PermissionOverwrite> findBySectionIs(Section section);

    List<PermissionOverwrite> findByGroupIs(Group group);
}
