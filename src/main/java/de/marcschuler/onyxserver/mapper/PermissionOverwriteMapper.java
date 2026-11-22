package de.marcschuler.onyxserver.mapper;

import de.marcschuler.onyxserver.data.Tag;
import de.marcschuler.onyxserver.data.permission.PermissionOverwrite;
import de.marcschuler.onyxserver.dto.data.PermissionOverwriteDTO;
import de.marcschuler.onyxserver.repository.ChannelRepository;
import de.marcschuler.onyxserver.repository.GroupRepository;
import de.marcschuler.onyxserver.repository.SectionRepository;
import de.marcschuler.onyxserver.repository.TagRepository;
import de.marcschuler.onyxserver.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Written by hand instead of MapStruct: the DTO references sections, tags, channels, groups and users by id,
 * and an id that does not exist must be rejected instead of mapped to null.
 */
@Component
@RequiredArgsConstructor
public class PermissionOverwriteMapper {

    private final SectionRepository sectionRepository;
    private final TagRepository tagRepository;
    private final ChannelRepository channelRepository;
    private final GroupRepository groupRepository;
    private final UserRepository userRepository;

    public PermissionOverwriteDTO mapToDTO(PermissionOverwrite overwrite) {
        return new PermissionOverwriteDTO(
                overwrite.getId(),
                overwrite.getScope(),
                overwrite.getSection() != null ? overwrite.getSection().getId() : null,
                new ArrayList<>(overwrite.getTags().stream().map(Tag::getId).toList()),
                overwrite.getChannel() != null ? overwrite.getChannel().getId() : null,
                overwrite.getSubject(),
                overwrite.getGroup() != null ? overwrite.getGroup().getId() : null,
                overwrite.getUser() != null ? overwrite.getUser().getId() : null,
                new HashSet<>(overwrite.getAllow()),
                new HashSet<>(overwrite.getDeny()),
                new HashMap<>(overwrite.getLimits())
        );
    }

    /**
     * Copies everything except id and server onto the overwrite. Whether the result is valid
     * (e.g. the target matches the scope) is checked by {@link de.marcschuler.onyxserver.data.permission.validation.ValidPermissionOverwrite}.
     *
     * @throws ResponseStatusException 400 if a referenced section, tag, channel, group or user does not exist
     */
    public PermissionOverwrite update(PermissionOverwrite overwrite, PermissionOverwriteDTO dto) {
        overwrite.setScope(dto.getScope());
        overwrite.setSection(dto.getSectionId() != null ? find(sectionRepository, dto.getSectionId(), "Section") : null);
        overwrite.getTags().clear();
        overwrite.getTags().addAll(tags(dto.getTagIds()));
        overwrite.setChannel(dto.getChannelId() != null ? find(channelRepository, dto.getChannelId(), "Channel") : null);

        overwrite.setSubject(dto.getSubject());
        overwrite.setGroup(dto.getGroupId() != null ? find(groupRepository, dto.getGroupId(), "Group") : null);
        overwrite.setUser(dto.getUserId() != null ? find(userRepository, dto.getUserId(), "User") : null);

        // the collections are changed in place, Hibernate tracks them
        overwrite.getAllow().clear();
        overwrite.getAllow().addAll(nullToEmpty(dto.getAllow()));
        overwrite.getDeny().clear();
        overwrite.getDeny().addAll(nullToEmpty(dto.getDeny()));
        overwrite.getLimits().clear();
        if (dto.getLimits() != null)
            overwrite.getLimits().putAll(dto.getLimits());
        return overwrite;
    }

    private List<Tag> tags(@Nullable List<UUID> ids) {
        if (ids == null || ids.isEmpty())
            return List.of();
        var distinct = Set.copyOf(ids);
        var tags = tagRepository.findAllById(distinct);
        if (tags.size() != distinct.size())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tags " + ids + " do not all exist");
        return tags;
    }

    private static <T, ID> T find(JpaRepository<T, ID> repository, ID id, String type) {
        return repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, type + " " + id + " does not exist"));
    }

    private static <T> Collection<T> nullToEmpty(@Nullable Collection<T> collection) {
        return collection != null ? collection : List.of();
    }
}
