package de.marcschuler.onyxserver.service;

import de.marcschuler.onyxserver.data.Server;
import de.marcschuler.onyxserver.data.permission.PermissionOverwrite;
import de.marcschuler.onyxserver.dto.data.PermissionOverwriteDTO;
import de.marcschuler.onyxserver.mapper.PermissionOverwriteMapper;
import de.marcschuler.onyxserver.repository.PermissionOverwriteRepository;
import de.marcschuler.onyxserver.service.websocket.ServerStateChangedEvent;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Creates, edits and deletes permission overwrites. Checking permissions is done by {@link PermissionService}.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PermissionOverwriteService {

    private final PermissionOverwriteRepository permissionOverwriteRepository;
    private final PermissionOverwriteMapper permissionOverwriteMapper;
    private final Validator validator;
    private final ApplicationEventPublisher applicationEventPublisher;

    /**
     * @return all overwrites of the server, unsorted (see {@link PermissionOverwrite#compareTo} for evaluation order)
     */
    public List<PermissionOverwrite> all(Server server) {
        return permissionOverwriteRepository.findByServerIs(server);
    }

    public Optional<PermissionOverwrite> get(UUID id) {
        return permissionOverwriteRepository.findById(id);
    }

    @Transactional
    public PermissionOverwrite create(Server server, PermissionOverwriteDTO dto) {
        var overwrite = new PermissionOverwrite();
        overwrite.setServer(server);
        permissionOverwriteMapper.update(overwrite, dto);
        return save(overwrite);
    }

    @Transactional
    public PermissionOverwrite edit(PermissionOverwrite overwrite, PermissionOverwriteDTO dto) {
        permissionOverwriteMapper.update(overwrite, dto);
        return save(overwrite);
    }

    public void delete(PermissionOverwrite overwrite) {
        permissionOverwriteRepository.delete(overwrite);
        log.info("Deleted permission overwrite {} ({} {})", overwrite.getId(), overwrite.getScope(), overwrite.getSubject());
        applicationEventPublisher.publishEvent(ServerStateChangedEvent.all());
    }

    /**
     * Validates before saving, so an invalid overwrite is rejected with 400 instead of failing on commit
     *
     * @throws ConstraintViolationException if the overwrite is invalid, see {@link de.marcschuler.onyxserver.data.permission.validation.ValidPermissionOverwrite}
     */
    private PermissionOverwrite save(PermissionOverwrite overwrite) {
        var violations = validator.validate(overwrite);
        if (!violations.isEmpty())
            throw new ConstraintViolationException(violations);
        var saved = permissionOverwriteRepository.save(overwrite);
        log.info("Saved permission overwrite {} ({} {})", saved.getId(), saved.getScope(), saved.getSubject());
        // any overwrite can change what clients see. Handled after the commit
        applicationEventPublisher.publishEvent(ServerStateChangedEvent.all());
        return saved;
    }
}
