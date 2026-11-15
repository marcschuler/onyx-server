package de.marcschuler.onyxserver.service;

import de.marcschuler.onyxserver.data.Chat;
import de.marcschuler.onyxserver.data.User;
import de.marcschuler.onyxserver.data.file.File;
import de.marcschuler.onyxserver.data.file.FileScope;
import de.marcschuler.onyxserver.data.file.Hash;
import de.marcschuler.onyxserver.error.InvalidMessageException;
import de.marcschuler.onyxserver.repository.FileRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class FileService {

    private final FileRepository fileRepository;
    private final StorageService storageService;

    /**
     * Guards writing and deleting stored data. Files with the same content share their stored data,
     * so the data of a deleted file must not be removed while the same content is uploaded again.
     */
    private final Object storageLock = new Object();

    public Optional<File> get(UUID id) {
        return fileRepository.findById(id);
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
        if (scope == FileScope.CHAT)
            throw new IllegalArgumentException("Files are attached to a chat with attach()");
        if (scope.isServerOwned() && owner != null)
            throw new IllegalArgumentException("Files of " + scope + " are owned by the server, not by a user");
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
            storageService.writeFile(hash, bytes);
            fileRepository.save(f);
        }
        return f;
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
     * @throws InvalidMessageException if the file does not exist or can not be attached by the user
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
        file.setScope(scope);
        file.setChat(chat);
        if (scope.isServerOwned())
            file.setOwner(null);
        return fileRepository.save(file);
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
