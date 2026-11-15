package de.marcschuler.onyxserver.service;

import de.marcschuler.onyxserver.data.Chat;
import de.marcschuler.onyxserver.data.User;
import de.marcschuler.onyxserver.data.file.File;
import de.marcschuler.onyxserver.data.file.FileScope;
import de.marcschuler.onyxserver.data.permission.Permission;
import de.marcschuler.onyxserver.error.webclient.PermissionDeniedException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/**
 * Decides who can see a {@link File}: exactly the users that can see what the file is attached to, see {@link FileScope}.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class FileAccessService {

    private final FileService fileService;
    private final ChannelService channelService;
    private final PermissionService permissionService;

    /**
     * Returns a file the user is allowed to see (download, preview)
     *
     * @param user the user, {@code null} if not authenticated
     * @throws ResponseStatusException 401 if not authenticated, 404 if the file does not exist or the user can not see it.
     *                                 Both are answered the same, so nobody can find out if a file exists
     */
    public File getReadable(UUID fileId, @Nullable User user) {
        var viewer = requireAuthenticated(user);
        return fileService.get(fileId)
                .filter(file -> canRead(viewer, file))
                .orElseThrow(FileAccessService::notFound);
    }

    /**
     * Checks that the user is allowed to see the file
     *
     * @param user the user, {@code null} if not authenticated
     * @throws ResponseStatusException 401 if not authenticated, 404 if the user can not see the file
     */
    public void checkRead(@Nullable User user, File file) {
        if (!canRead(requireAuthenticated(user), file))
            throw notFound();
    }

    public boolean canRead(User user, File file) {
        return switch (file.getScope()) {
            case UNATTACHED -> file.isOwnedBy(user);
            case CHAT -> canReadChat(user, file.getChat());
            // everyone who is logged in can see the server, the users and the groups
            case SERVER, USER_AVATAR, GROUP_ICON -> true;
        };
    }

    /**
     * Same rule as reading the messages of the chat (see ChatController), so a file is visible exactly to the users
     * that can see the message it belongs to
     */
    private boolean canReadChat(User user, Chat chat) {
        var channel = channelService.getByChat(chat);
        if (channel.isEmpty())
            return true;
        try {
            permissionService.verifyAccess(user, channel.get().getSection(), channel.get(), Permission.CHANNEL_MESSAGE_READ);
            return true;
        } catch (PermissionDeniedException e) {
            log.debug("User {} can not read the files of chat {}: {}", user.getId(), chat.getId(), e.getMessage());
            return false;
        }
    }

    private static User requireAuthenticated(@Nullable User user) {
        if (user == null)
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Not authenticated");
        return user;
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "File not found");
    }
}
