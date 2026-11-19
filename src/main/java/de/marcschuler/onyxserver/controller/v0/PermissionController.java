package de.marcschuler.onyxserver.controller.v0;

import de.marcschuler.onyxserver.data.permission.Permission;
import de.marcschuler.onyxserver.data.permission.PermissionOverwrite;
import de.marcschuler.onyxserver.dto.data.PermissionOverwriteDTO;
import de.marcschuler.onyxserver.mapper.PermissionOverwriteMapper;
import de.marcschuler.onyxserver.service.PermissionOverwriteService;
import de.marcschuler.onyxserver.service.PermissionService;
import de.marcschuler.onyxserver.service.ServerService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/**
 * Permission overwrites of the server.
 */
@RestController
@RequestMapping(value = "/v0/permission",
        produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
public class PermissionController {

    private final PermissionOverwriteService permissionOverwriteService;
    private final PermissionService permissionService;
    private final ServerService serverService;

    private final PermissionOverwriteMapper permissionOverwriteMapper;

    /**
     * @return all overwrites, in evaluation order
     */
    @GetMapping
    public List<PermissionOverwriteDTO> all() {
        permissionService.checkControllerAccess(null, Permission.SERVER_PERMISSION);

        return permissionOverwriteService.all(serverService.defaultServer()).stream()
                .sorted()
                .map(permissionOverwriteMapper::mapToDTO)
                .toList();
    }

    @GetMapping("{id}")
    public PermissionOverwriteDTO get(@PathVariable UUID id) {
        permissionService.checkControllerAccess(null, Permission.SERVER_PERMISSION);

        return permissionOverwriteMapper.mapToDTO(overwrite(id));
    }

    @PostMapping
    public PermissionOverwriteDTO create(@RequestBody PermissionOverwriteDTO dto) {
        permissionService.checkControllerAccess(null, Permission.SERVER_PERMISSION);

        var overwrite = permissionOverwriteService.create(serverService.defaultServer(), dto);
        return permissionOverwriteMapper.mapToDTO(overwrite);
    }

    @PutMapping("{id}")
    public PermissionOverwriteDTO edit(@PathVariable UUID id, @RequestBody PermissionOverwriteDTO dto) {
        permissionService.checkControllerAccess(null, Permission.SERVER_PERMISSION);

        var overwrite = permissionOverwriteService.edit(overwrite(id), dto);
        return permissionOverwriteMapper.mapToDTO(overwrite);
    }

    @DeleteMapping("{id}")
    public void delete(@PathVariable UUID id) {
        permissionService.checkControllerAccess(null, Permission.SERVER_PERMISSION);

        permissionOverwriteService.delete(overwrite(id));
    }

    private PermissionOverwrite overwrite(UUID id) {
        return permissionOverwriteService.get(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Permission overwrite " + id + " not found"));
    }
}
