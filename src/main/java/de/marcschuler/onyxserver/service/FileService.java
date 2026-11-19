package de.marcschuler.onyxserver.service;

import de.marcschuler.onyxserver.data.Channel;
import de.marcschuler.onyxserver.data.Chat;
import de.marcschuler.onyxserver.data.Server;
import de.marcschuler.onyxserver.data.User;
import de.marcschuler.onyxserver.data.file.File;
import de.marcschuler.onyxserver.data.file.FileScope;
import de.marcschuler.onyxserver.data.file.Hash;
import de.marcschuler.onyxserver.data.permission.Permission;
import de.marcschuler.onyxserver.data.permission.ResourceLimit;
import de.marcschuler.onyxserver.error.InvalidMessageException;
import de.marcschuler.onyxserver.error.ResourceLimitExceededException;
import de.marcschuler.onyxserver.error.webclient.PermissionDeniedException;
import de.marcschuler.onyxserver.repository.ChannelRepository;
import de.marcschuler.onyxserver.repository.FileRepository;
import de.marcschuler.onyxserver.repository.ServerRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class FileService {

    private final FileRepository fileRepository;
    private final StorageService storageService;
    private final PermissionService permissionService;
    // not ServerService: ServerService → ChatService → FileService would be a dependency cycle
    private final ServerRepository serverRepository;
    private final ChannelRepository channelRepository;

    /**
     * Guards writing and deleting stored data. Files with the same content share their stored data,
     * so the data of a deleted file must not be removed while the same content is uploaded again.
     */
    private final Object storageLock = new Object();

    public Optional<File> get(UUID id) {
        return fileRepository.findById(id);
    }

    /**
     * @param user the owner, or {@code null} for the files owned by the server itself
     * @return all files owned by the user, attached or not
     */
    public List<File> allFilesFromUser(@Nullable User user) {
        return user != null ? fileRepository.findByOwner(user) : fileRepository.findByOwnerIsNull();
    }

    /**
     * @return all files owned by the server itself, e.g. the server icon, server description files and group icons
     */
    public List<File> allFilesFromServer() {
        return allFilesFromUser(null);
    }

    /**
     * Total size in bytes of the files a user owns, as counted for the storage quota:
     * attached and unattached files and the current avatar. Replaced avatars waiting for the housekeeping don't count.
     */
    public long totalFileSizeForUser(User user) {
        return fileRepository.totalSizeByOwner(user);
    }

    /**
     * Stores an uploaded file that is not attached to anything yet.
     * Until it is attached with {@link #attach}, only the owner can see it.
     *
     * @param file  the uploaded file
     * @param owner the owning user, or {@code null} if the file is owned by the server itself
     */
    public File uploadFile(MultipartFile file, @Nullable User owner) throws IOException {
        return uploadFile(file, owner, FileScope.UNATTACHED);
    }

    /**
     * Stores an uploaded file that is attached right away, e.g. an avatar
     *
     * @param file  the uploaded file
     * @param owner the owning user, or {@code null} if the file is owned by the server itself.
     *              Must be {@code null} for server-managed scopes, see {@link FileScope#isServerOwned()}
     * @param scope what the file is attached to. Files are attached to a chat with {@link #attach}
     */
    public File uploadFile(MultipartFile file, @Nullable User owner, FileScope scope) throws IOException {
        return uploadFile(file, owner, scope, null);
    }

    /**
     * Stores an uploaded file. For a user-owned file, the owner's upload size and storage quota are checked
     * (see {@link ResourceLimit}). Files owned by the server are only bounded by
     * {@code spring.servlet.multipart.max-file-size}, which should equal the hard cap of {@link ResourceLimit#UPLOAD_MAX_BYTES}.
     *
     * @param file    the uploaded file
     * @param owner   the owning user, or {@code null} if the file is owned by the server itself.
     *                Must be {@code null} for server-managed scopes, see {@link FileScope#isServerOwned()}
     * @param scope   what the file is attached to. Files are attached to a chat with {@link #attach}
     * @param channel the channel the file is meant for, if known. Channels can allow larger files.
     *                The size is checked again when the file is attached, so this only rejects too large files early
     * @throws ResourceLimitExceededException if the file is too large or the owner's storage quota is exceeded
     */
    public File uploadFile(MultipartFile file, @Nullable User owner, FileScope scope, @Nullable Channel channel) throws IOException {
        if (scope == FileScope.CHAT)
            throw new IllegalArgumentException("Files are attached to a chat with attach()");
        if (scope.isServerOwned() && owner != null)
            throw new IllegalArgumentException("Files of " + scope + " are owned by the server, not by a user");

        var server = owner != null ? server() : null;
        // checked before the file is read into memory
        if (owner != null)
            verifyUpload(owner, file.getSize(), server, channel);

        var bytes = file.getInputStream().readAllBytes(); //TODO use input stream for larger files
        var hash = new Hash(Hash.HashType.SHA_256, storageService.hash(bytes));
        var f = new File();
        f.setSize(bytes.length);
        f.setCreated(Instant.now());
        f.setFilename(file.getOriginalFilename());
        f.setContentType(file.getContentType());
        f.setHash(hash);
        f.setOwner(owner);
        f.setScope(scope);
        synchronized (storageLock) {
            // checked and saved under the lock, so parallel uploads can't both pass the quota
            if (owner != null)
                verifyStorageQuota(owner, bytes.length, scope, server);
            storageService.writeFile(hash, bytes);
            fileRepository.save(f);
        }
        return f;
    }

    /**
     * Checks that the user may upload the file to the channel ({@link Permission#CHANNEL_CHAT_UPLOADFILE}) and that it is not too large.
     * Without a channel only the server-wide size applies.
     *
     * @throws PermissionDeniedException      if the user may not upload files to the channel
     * @throws ResourceLimitExceededException if the file is larger than the user may upload there
     */
    private void verifyUpload(User uploader, long size, Server server, @Nullable Channel channel) {
        var section = channel != null ? channel.getSection() : null;
        if (channel != null)
            permissionService.verifyAccess(uploader, server, section, channel, Permission.CHANNEL_CHAT_UPLOADFILE);
        var max = permissionService.resolveLimit(uploader, server, section, channel, ResourceLimit.UPLOAD_MAX_BYTES);
        if (size > max)
            throw new ResourceLimitExceededException("File is too large", ResourceLimit.UPLOAD_MAX_BYTES, max);
    }

    /**
     * @throws ResourceLimitExceededException if the file does not fit into the owner's storage quota
     */
    private void verifyStorageQuota(User owner, long size, FileScope scope, Server server) {
        var used = totalFileSizeForUser(owner);
        // a new avatar replaces the current one, which then no longer counts
        var avatar = owner.getAvatar();
        if (scope == FileScope.USER_AVATAR && avatar != null && avatar.isOwnedBy(owner))
            used -= avatar.getSize();

        var quota = permissionService.resolveLimit(owner, server, null, null, ResourceLimit.STORAGE_QUOTA_BYTES);
        if (used + size > quota)
            throw new ResourceLimitExceededException("Storage quota exceeded", ResourceLimit.STORAGE_QUOTA_BYTES, quota);
    }

    /**
     * The only server, same as {@code ServerService#defaultServer()}
     */
    private Server server() {
        return serverRepository.findAll().getFirst();
    }

    /**
     * Attaches an uploaded file, e.g. to a message. Only the owner can attach a file and only once,
     * so nobody can make a file visible somewhere else just by knowing its id.
     * A file that is already attached to the same target can be used again, e.g. when the server description is saved again.
     * Files attached to a server-managed resource (e.g. the server description) are taken over by the server
     * and do not belong to the uploader anymore, see {@link FileScope#isServerOwned()}.
     *
     * @param fileId the file
     * @param actor  the user attaching the file
     * @param scope  what the file is attached to
     * @param chat   the chat for {@link FileScope#CHAT}, {@code null} otherwise
     * @return the attached file
     * @throws InvalidMessageException        if the file does not exist or can not be attached by the user
     * @throws ResourceLimitExceededException if the file is larger than the user may upload to the target
     */
    @Transactional
    public File attach(UUID fileId, User actor, FileScope scope, @Nullable Chat chat) {
        if (scope == FileScope.UNATTACHED || (scope == FileScope.CHAT) != (chat != null))
            throw new IllegalArgumentException("Can not attach a file to " + scope + " with chat " + chat);

        var file = fileRepository.findById(fileId)
                .orElseThrow(() -> new InvalidMessageException("File " + fileId + " cannot be attached"));
        if (isAttachedTo(file, scope, chat))
            return file;
        if (file.getScope() != FileScope.UNATTACHED || !file.isOwnedBy(actor)) {
            log.warn("User {} tried to attach file {} ({}) to {}", actor.getId(), fileId, file.getScope(), scope);
            throw new InvalidMessageException("File " + fileId + " cannot be attached");
        }
        // the file may have been uploaded for another channel or none, so it is checked against the target
        var channel = chat != null ? channelOf(chat) : null;
        verifyUpload(actor, file.getSize(), server(), channel);

        file.setScope(scope);
        file.setChat(chat);
        if (scope.isServerOwned())
            file.setOwner(null);
        return fileRepository.save(file);
    }

    /**
     * Every chat currently belongs to a channel, so a chat without one is a bug
     */
    private Channel channelOf(Chat chat) {
        return channelRepository.findChannelByChatIs(chat)
                .orElseThrow(() -> new IllegalStateException("Chat " + chat.getId() + " has no channel"));
    }

    private boolean isAttachedTo(File file, FileScope scope, @Nullable Chat chat) {
        if (file.getScope() != scope)
            return false;
        if (chat == null)
            return true;
        return file.getChat() != null && file.getChat().getId().equals(chat.getId());
    }

    /**
     * Deletes files that are not used anywhere and were created before the cutoff,
     * e.g. uploads that were never attached or the old avatar after a new one was set.
     * The stored data is deleted once no file uses it anymore.
     *
     * @return the number of deleted files
     */
    public int deleteUnusedFiles(Instant cutoff) {
        var deleted = 0;
        for (var file : fileRepository.findUnused(cutoff)) {
            try {
                delete(file);
                deleted++;
            } catch (IOException | RuntimeException e) {
                log.error("Could not delete unused file {}", file.getId(), e);
            }
        }
        return deleted;
    }

    private void delete(File file) throws IOException {
        synchronized (storageLock) {
            fileRepository.delete(file);
            if (!fileRepository.existsByHash(file.getHash()))
                storageService.delete(file.getHash());
        }
        log.info("Deleted unused file {} ({}, {})", file.getId(), file.getFilename(), file.getScope());
    }
}
