package de.marcschuler.onyxserver.webclient.messages.server;

import de.marcschuler.onyxserver.dto.data.SectionExtendedDTO;
import de.marcschuler.onyxserver.dto.data.ServerDTO;
import de.marcschuler.onyxserver.dto.data.UserSimpleDTO;
import de.marcschuler.onyxserver.webclient.messages.MessageBody;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * Sends the whole server tree state when the client is connected
 * to populate the client.
 * Guaranteed to only be send once when the client is authenticated
 */
public record ServerStateMessage(@NotNull ServerDTO server, @NotNull List<SectionExtendedDTO> sections,
                                 @NotNull List<UserSimpleDTO> users,
                                 @NotNull List<UserSimpleDTO> usersNotInChannel) implements MessageBody {

}
