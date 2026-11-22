package de.marcschuler.onyxserver.data.permission;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;

@RequiredArgsConstructor
public enum Permission {

    ADMINISTRATOR(null),                   // can do anything
    /*
       SERVER MANAGEMENT
        */
    SERVER(null),
    SERVER_MANAGE(null),                   // edit description and avatar
    SERVER_MANAGE_NAME(null),              // change name of the server
    SERVER_MANAGE_DESCRIPTION(null),       // edit the server description
    SERVER_MANAGE_AVATAR(null),            // edit the server avatar
    SERVER_MANAGE_REACTIONS(null),         // edit the emojis allowed for reactions
    SERVER_MANAGE_PASSWORD(null),          // set or remove the server password

    SERVER_PERMISSION(null),

    SERVER_GROUP(null),
    SERVER_GROUP_CREATE(null),             // create a group
    SERVER_GROUP_EDIT(null),               // edit a group
    SERVER_GROUP_DELETE(null),             // delete a group

    SERVER_SECTION(null),                  // on a server-level change sections
    SERVER_SECTION_CREATE(null),           // create a section
    SERVER_SECTION_MOVE(null),             // move a section

    SERVER_INVITE(null),                   // manage invites

    /*
    SECTION MANAGEMENT
     */
    SECTION(null),
    SECTION_VIEW(null),                    // can see the section and it's channels
    SECTION_EDIT(null),                    // edit a section
    SECTION_DELETE(null),                  // delete a section

    SECTION_CHANNEL(null),
    SECTION_CHANNEL_CREATE(null),          // create a channel in this section
    SECTION_CHANNEL_ORDER(null),           // recorder a channel in this section
    SECTION_CHANNEL_MOVE(null),            // move a channel in this section

    /*
    CHANNEL MANAGEMENT
     */
    CHANNEL(null),
    CHANNEL_VIEW(null),                    // see a channel in the server tree
    CHANNEL_INTERACT(CHANNEL_VIEW),        // basic interaction with a channel
    CHANNEL_INTERACT_VIEW(CHANNEL_VIEW),   // can see a channel
    CHANNEL_INTERACT_JOIN(CHANNEL_VIEW),   // join a channel
    CHANNEL_MANAGE(CHANNEL_VIEW),
    CHANNEL_MANAGE_EDIT(CHANNEL_VIEW),     // edit the channel
    CHANNEL_MANAGE_DELETE(CHANNEL_VIEW),   // delete the channel

    CHANNEL_CHAT(CHANNEL_VIEW),
    CHANNEL_CHAT_WRITE(CHANNEL_VIEW),      // write a message into a chat.
    CHANNEL_CHAT_READ(CHANNEL_VIEW),       // read messages.
    CHANNEL_CHAT_DELETE(CHANNEL_VIEW),     // delete messages from other
    CHANNEL_CHAT_REACT(CHANNEL_VIEW),      // react to a message (removing a reaction does not require permissions)
    CHANNEL_CHAT_UPLOADFILE(CHANNEL_VIEW), // send files in the chat (also needs CHANNEL_CHAT_WRITE). Size: ResourceLimit.UPLOAD_MAX_BYTES

    /*
        USER MANAGEMENT
     */
    USER(null),
    USER_AVATAR(null),                     // remove a user avatar
    USER_BAN(null),
    USER_BAN_PERMANENT(null),              // ban a user
    USER_BAN_TEMPORARY(null),              // ban a user temporary (for max values see Group settings)
    USER_UNBAN(null),
    USER_UNBAN_PERMANENT(null),            // unban a user
    USER_UNBAN_TEMPORARY(null),            // unban a temporary banned user
    USER_ACTIVATE(null),                   // activate a user account
    USER_KICK(null),                       // kick a user
    USER_KICK_SERVER(null),                // kick a user from server
    USER_KICK_CHANNEL(null),               // kick a user from channel
    USER_GROUP(null),                      // add or remove group from a user
    USER_GROUP_HIGHER(null),               // add a higher group
    USER_GROUP_EQUAL(null),                // add a equal group (mod -> mod)
    USER_GROUP_LOWER(null),                // add or remove a group but only with a lower priority

    /*
        SELF - things users should do
     */
    SELF(null),
    SELF_AVATAR(null),                     // upload an avatar - removing should always be possible
    SELF_GAMEINTEGRATION(null),            // basic gameintegration ability
    SELF_GAMEINTEGRATION_STEAM(null)       // allow steam game integration

    ;
    /**
     * Must be allowed before this permission, e.g. CHANNEL_VIEW for every channel permission. Checked recursively.
     * Java rejects references to constants declared further down, so a precheck is always declared above
     * and prechecks can't form a cycle.
     */
    @Getter
    private final @Nullable Permission precheck;

    /**
     * The parent by name, e.g. CHANNEL_CHAT_WRITE → CHANNEL_CHAT. Null for a root element.
     * Every parent must exist, otherwise the enum fails to load.
     */
    @Getter
    private @Nullable Permission parent;

    /**
     * The top-level element, e.g. CHANNEL for CHANNEL_CHAT_WRITE. Null for a root element.
     */
    @Getter
    private @Nullable Permission root;

    /**
     * True if no other permission has this one as parent. Only leaves may be checked, see PermissionService#verifyAccess:
     * checking a parent would deny a user who is only allowed one of its children.
     */
    @Getter
    private boolean leaf = true;

    // Runs once after all constants exist (a constant can't look up others in its constructor).
    // The fields are only written here. A missing parent fails class loading and with it the application start.
    static {
        var byName = new HashMap<String, Permission>();
        for (var permission : values())
            byName.put(permission.name(), permission);

        for (var permission : values()) {
            var name = permission.name();
            var lastUnderscore = name.lastIndexOf('_');
            if (lastUnderscore < 0)
                continue; // root element

            var parentName = name.substring(0, lastUnderscore);
            permission.parent = byName.get(parentName);
            if (permission.parent == null)
                throw new IllegalStateException("Permission " + name + " has no parent " + parentName);

            permission.root = byName.get(name.substring(0, name.indexOf('_')));
            permission.parent.leaf = false;
        }

        // only leaves can be checked, so a precheck that is not a leaf could never pass
        for (var permission : values())
            if (permission.precheck != null && !permission.precheck.leaf)
                throw new IllegalStateException("Precheck " + permission.precheck + " of " + permission + " is not a leaf");
    }
}
