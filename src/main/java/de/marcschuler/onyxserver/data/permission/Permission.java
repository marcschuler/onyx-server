package de.marcschuler.onyxserver.data.permission;

import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

public enum Permission {

    ADMINISTRATOR,                  // can do anything
    /*
       SERVER MANAGEMENT
        */
    SERVER,
    SERVER_MANAGE,                // edit description and avatar
    SERVER_MANAGE_NAME,           // change name of the server
    SERVER_MANAGE_DESCRIPTION,    // edit the server description
    SERVER_MANAGE_AVATAR,         // edit the server avatar

    SERVER_GROUP,
    SERVER_GROUP_CREATE,        // create a group
    SERVER_GROUP_EDIT,          // edit a group
    SERVER_GROUP_DELETE,        // delete a group

    SERVER_SECTION,             // on a server-level change sections
    SERVER_SECTION_CREATE,      // create a section
    SERVER_SECTION_MOVE,        // move a section

    SERVER_INVITE,              // manage invites

    /*
    SECTION MANAGEMENT
     */
    SECTION,
    SECTION_VIEW,               // can see the section and it's channels
    SECTION_EDIT,               // edit a section
    SECTION_DELETE,             // delete a section

    SECTION_CHANNEL,
    SECTION_CHANNEL_CREATE,     // create a channel in this section
    SECTION_CHANNEL_ORDER,      // recorder a channel in this section
    SECTION_CHANNEL_MOVE,       // move a channel in this section

    /*
    CHANNEL MANAGEMENT
     */
    CHANNEL,
    CHANNEL_INTERACT,           // basic interaction with a channel
    CHANNEL_INTERACT_VIEW,      // can see a channel
    CHANNEL_INTERACT_JOIN,      // join a channel
    CHANNEL_MANAGE,
    CHANNEL_MANAGE_EDIT,        // edit the channel
    CHANNEL_MANAGE_DELETE,      // delete the channel

    CHANNEL_CHAT,
    CHANNEL_CHAT_WRITE,      // write a message into a chat.
    CHANNEL_CHAT_READ,       // read messages.
    CHANNEL_CHAT_DELETE,     // delete messages from other
    CHANNEL_CHAT_REACT,      // react to a message (removing a reaction does not require permissions)
    
    /*
        USER MANAGEMENT
     */
    USER,
    USER_AVATAR_REMOVE,             // remove a user avatar
    USER_BAN_BAN,                   // ban a user
    USER_BAN_BANTEMPORARY,          // ban a user temporary
    USER_BAN_UNBAN,                 // unban a user
    USER_ACTIVATE,                  // activate a user account
    USER_KICK,                      // kick a user
    USER_KICK_SERVER,               // kick a user from server
    USER_KICK_CHANNEL,              // kick a user from channel
    USER_GROUP,                     // add or remove group from a user
    USER_GROUP_HIGHER,              // add a higher group
    USER_GROUO_EQUAL,               // add a equal group (mod -> mod)
    USER_GROUP_LOWER,               // add or remove a group but only with a lower priority

    /*
        SELF - things users should do
     */
    SELF,
    SELF_AVATAR;                    // upload an avatar - removing should always be possible


    // initialized after all constants exist (the constants can't look each other up in their constructor)
    private static final Map<String, Permission> BY_NAME = Arrays.stream(values())
            .collect(Collectors.toMap(Enum::name, Function.identity()));

    /**
     * The closest existing ancestor by name, e.g. CHANNEL_MESSAGE_WRITE → CHANNEL_MESSAGE.
     * Skips missing intermediate nodes: CHANNEL_USER_KICK → CHANNEL (there is no CHANNEL_USER).
     *
     * @return the parent, or null for a root element
     */
    public @Nullable Permission getParent() {
        var name = name();
        for (int i = name.lastIndexOf('_'); i > 0; i = name.lastIndexOf('_', i - 1)) {
            var parent = BY_NAME.get(name.substring(0, i));
            if (parent != null)
                return parent;
        }
        return null;
    }

    /**
     * The top-level element, e.g. CHANNEL for CHANNEL_MESSAGE_WRITE.
     *
     * @return the root, or null if this is a root element
     */
    public @Nullable Permission getRoot() {
        var i = name().indexOf('_');
        return i < 0 ? null : BY_NAME.get(name().substring(0, i));
    }
}
