package de.marcschuler.onyxserver.mapper;

import com.nimbusds.jose.jwk.OctetKeyPair;
import de.marcschuler.onyxserver.config.WebRTConfig;
import de.marcschuler.onyxserver.data.*;
import de.marcschuler.onyxserver.data.file.File;
import de.marcschuler.onyxserver.dto.IceServer;
import de.marcschuler.onyxserver.dto.SectionCreateDTO;
import de.marcschuler.onyxserver.dto.data.*;
import de.marcschuler.onyxserver.service.CryptoService;
import de.marcschuler.onyxserver.service.websocket.WebSocketService;
import de.marcschuler.onyxserver.webclient.WebClient;
import de.marcschuler.onyxserver.webclient.messages.server.ServerTreeChangeMessage;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.Named;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Mapper(componentModel = "spring", uses = {MessageMapper.class, MessageContentMapper.class, GroupMapper.class})
public abstract class ServerMapper {

    @Autowired
    private CryptoService cryptoService;

    /*
     * SERVER
     */

    /**
     *
     * @param server the server
     * @return the tree WITHOUT populated user lists. See {@link WebSocketService#createServerTreeChangeEvent(WebClient)} ()} for a fully populated list
     */
    @Mapping(target = "server", source = "server")
    @Mapping(target = "users", source = "users")
    @Mapping(target = "usersNotInChannel", source = "usersNotInChannel")
    @Named("mapToChangeEvent")
    public abstract ServerTreeChangeMessage mapToChangeEvent(Server server, List<UserSimpleDTO> users, List<UserSimpleDTO> usersNotInChannel);

    @Mapping(target = "chatId", source = "chat.id")
    public abstract ChannelExtendedDTO mapToDTOExtended(Channel channel);

    public abstract SectionExtendedDTO mapToDTOExtended(Section section);


    @Mapping(target = "publicKey", source = "keys")
    public abstract ServerDTO mapToDTO(Server server);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "description", ignore = true)
    @Mapping(target = "icon", ignore = true)
    public abstract Server update(@MappingTarget Server server, ServerDTO dto);

    @Mapping(target = "password", expression = "java(settings.getPassword() != null)")
    public abstract ServerSettingsDTO mapToDTO(ServerSettings settings);

    @Mapping(target = "password", ignore = true)
    @Mapping(target = "server", ignore = true)
    public abstract ServerSettings mapFromDTO(ServerSettingsDTO dto);

    /**
     * SECTIONS
     */
    public abstract Section mapFromDTO(SectionDTO sectionDTO);

    public abstract Section mapFromDTO(SectionCreateDTO sectionCreateDTO);

    public abstract SectionDTO mapToDTO(Section section);

    @Mapping(target = "id", ignore = true)
    public abstract Section update(@MappingTarget Section section, SectionDTO dto);

    @Mapping(target = "chatId", source = "chat.id")
    public abstract ChannelDTO mapToDTO(Channel channel);

    public abstract Channel mapFromDTO(ChannelDTO channel);

    public abstract Channel update(@MappingTarget Channel channel, ChannelDTO channelDTO);

    @Mapping(target = "avatarId", source = "avatar.id")
    public abstract UserSimpleDTO mapToDTO(User user);

    /**
     * @param user      the user of a connected client, loaded by the caller (a client only keeps ids, see {@link WebClient})
     * @param channelId the channel the client is in, if any
     */
    public UserOnlineDTO mapToOnlineDTO(User user, @Nullable UUID channelId) {
        return new UserOnlineDTO(mapToDTO(user), channelId != null ? channelId.toString() : null);
    }

    public abstract List<UserSimpleDTO> mapToDTOList(List<User> user);

    public abstract UserExtendedDTO mapToDTOExtended(User user);

    @Mapping(target = "bannedBy", source = "bannedBy.id")
    public abstract UserBanDTO mapToDTO(UserBan ban);

    public abstract IceServer mapToDTO(WebRTConfig.IceConfig iceConfig);

    public abstract List<IceServer> mapToDTO(List<WebRTConfig.IceConfig> iceConfig);

    /**
     * OTHER
     */
    public abstract FileDTO mapToDTO(File file);

    Map<String, Object> mapKeyToJWKString(OctetKeyPair keyPair) {
        return keyPair.toJSONObject();
    }
}
