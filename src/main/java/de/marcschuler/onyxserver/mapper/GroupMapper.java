package de.marcschuler.onyxserver.mapper;

import de.marcschuler.onyxserver.data.Group;
import de.marcschuler.onyxserver.dto.GroupCreateDTO;
import de.marcschuler.onyxserver.dto.data.GroupDTO;
import de.marcschuler.onyxserver.dto.data.SimpleGroupDTO;
import org.mapstruct.Mapper;
import org.mapstruct.MappingTarget;
import org.mapstruct.SubclassExhaustiveStrategy;

import java.util.List;
import java.util.Set;

/**
 * Groups hold no permissions, see {@link PermissionOverwriteMapper} for those
 */
@Mapper(componentModel = "spring", subclassExhaustiveStrategy = SubclassExhaustiveStrategy.RUNTIME_EXCEPTION)
public abstract class GroupMapper {

    public abstract List<GroupDTO> mapToDTO(Set<Group> groups);

    public abstract Group mapFromDTO(GroupDTO groupDTO);

    public abstract Group mapFromDTO(GroupCreateDTO groupCreateDTO);

    public abstract Group update(@MappingTarget Group group, GroupDTO groupDTO);

    public abstract GroupDTO mapToDTO(Group group);

    public abstract SimpleGroupDTO mapToSimpleDTO(Group group);
}
