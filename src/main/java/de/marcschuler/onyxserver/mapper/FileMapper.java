package de.marcschuler.onyxserver.mapper;

import com.nimbusds.jose.JOSEException;
import de.marcschuler.onyxserver.data.file.File;
import de.marcschuler.onyxserver.dto.data.FileDTO;
import de.marcschuler.onyxserver.service.AuthService;
import org.mapstruct.AfterMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;

/**
 * Maps files. Every {@link FileDTO} gets an access token for clients that can not send a bearer token,
 * see {@link AuthService#createFileJWT(File)}
 */
@Mapper(componentModel = "spring")
public abstract class FileMapper {

    @Autowired
    @Lazy
    private AuthService authService;

    @Mapping(target = "accessJwt", ignore = true)
    public abstract FileDTO mapToDTO(File file);

    @AfterMapping
    void addAccessJwt(File file, @MappingTarget FileDTO dto) {
        try {
            dto.setAccessJwt(authService.createFileJWT(file));
        } catch (JOSEException e) {
            throw new IllegalStateException("Could not create access token for file " + file.getId(), e);
        }
    }
}
