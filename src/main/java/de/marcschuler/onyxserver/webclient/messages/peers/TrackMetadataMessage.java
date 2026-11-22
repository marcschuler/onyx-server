package de.marcschuler.onyxserver.webclient.messages.peers;

import de.marcschuler.onyxserver.webclient.messages.MessageBody;
import de.marcschuler.onyxserver.webclient.messages.P2PMessage;
import jakarta.validation.constraints.NotNull;

/**
 * A peer-to-peer message that explains what kind of stream a newly created stream is
 * @param mid the mid of the tracks sender (is defined as string but may be a number)
 * @param label the label. either cameramic or screen
 */
public record TrackMetadataMessage(@NotNull String mid, @NotNull TrackMetaLabel label) implements P2PMessage {

    public enum TrackMetaLabel{
        CAMERAMIC,
        SCREEN
    }
}
