package de.marcschuler.onyxserver.repository;

import de.marcschuler.onyxserver.data.Channel;
import de.marcschuler.onyxserver.data.Server;
import de.marcschuler.onyxserver.data.permission.PermissionOverwrite;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PermissionOverwriteRepository extends JpaRepository<PermissionOverwrite, UUID> {

    List<PermissionOverwrite> findByServerIs(Server server);

    List<PermissionOverwrite> findByServerIsAndChannelIs(Server server, Channel channel);
}
