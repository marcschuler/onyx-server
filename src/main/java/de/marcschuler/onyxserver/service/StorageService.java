package de.marcschuler.onyxserver.service;

import de.marcschuler.onyxserver.data.file.File;
import de.marcschuler.onyxserver.data.file.Hash;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.codec.digest.DigestUtils;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Basic storage that only saves and reads files.
 * Files are saved in the directory specified in the environment.
 * Currently we create sha256 hashes and use that as path.
 * To seperate files into directories we currently use the first two bytes
 * as folder name, e.q. f1/f1c40...f
 *
 * @see PreviewCachedStorageService for a storage that can also generate previews
 */
@Slf4j
public class StorageService {

    private static final Set<MediaType> IMAGE_MEDIA_TYPES = Set.of(
            MediaType.IMAGE_JPEG, MediaType.IMAGE_PNG
    );

    @NotNull
    protected final Path basePath;

    /**
     * Whether the stored files are persistent.
     * Non-persistent storages only hold data that can be recreated (e.g. downloaded from an external source)
     * and may be cleared at any time.
     */
    @Getter
    private final boolean persistent;

    public StorageService(@NotNull Path basePath, boolean persistent) {
        this.basePath = basePath;
        this.persistent = persistent;
    }

    public boolean isImageType(MediaType mediaType) {
        return IMAGE_MEDIA_TYPES.contains(mediaType);
    }

    public boolean isImageType(MultipartFile file) {
        return isImageType(MediaType.parseMediaType(file.getContentType()));
    }

    public void writeFile(Hash hash, byte[] content) throws IOException {
        var path = pathFromHash(hash);
        Files.createDirectories(path.getParent());
        Files.write(path, content);
    }

    /**
     * Deletes the stored data of a hash, if it exists.
     * Files with the same content share their data, so only delete it if no file uses this hash anymore.
     */
    public void delete(Hash hash) throws IOException {
        Files.deleteIfExists(pathFromHash(hash));
    }

    public ResponseEntity<byte[]> buildResponse(File file) throws IOException {
        var disposition = ContentDisposition.attachment()
                .filename(file.getFilename())
                .build();
        return ResponseEntity.ok()
                //.contentType(MediaType.parseMediaType(file.getContentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentLength(file.getSize())
                .body(Files.readAllBytes(filePath(file.getHash())));
    }

    public InputStream streamContent(File file) throws IOException {
        var path = filePath(file.getHash());
        return Files.newInputStream(path);
    }

    public Path filePath(Hash hash) {
        return pathFromHash(hash);
    }

    public Path pathFromHash(Hash hash) {
        return hashDirectory(basePath, hash);
    }

    public String hash(byte[] data) {
        return DigestUtils.sha256Hex(data);
    }

    /**
     * Clears all cached data of this storage.
     * TODO not implemented yet
     */
    public void clearCache() {
        if (persistent)
            return;
        log.info("Deleting non-persistent files");
        deleteFileTree(basePath);
    }

    protected void deleteFileTree(Path directory){
        var counter = new AtomicInteger();
        var size = new AtomicLong();
        try {
            Files.walkFileTree(directory,new SimpleFileVisitor<>(){
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    counter.addAndGet(1);
                    size.addAndGet(Files.size(file));
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                    Files.delete(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
            log.info("Deleted {} files with {}kB",counter.get(),size.get()/1024);
        } catch (IOException e) {
            log.error("Error while deleting cache - only delete {} files", counter.get());
            throw new RuntimeException(e);
        }
    }

    /**
     * Resolves the location of a hash below the given root, e.q. {@code root/sha256-f1/f1c40...f}
     */
    protected static Path hashDirectory(Path root, Hash hash) {
        var hashString = StringUtils.cleanPath(hash.getHash());
        var typeString = hash.getType().getSafeName();
        var firstBytes = hashString.substring(0, 2);
        return root.resolve(typeString + "-" + firstBytes).resolve(hashString);
    }

}
