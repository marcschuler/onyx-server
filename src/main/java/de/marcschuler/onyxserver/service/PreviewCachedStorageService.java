package de.marcschuler.onyxserver.service;

import de.marcschuler.onyxserver.data.file.File;
import de.marcschuler.onyxserver.data.file.Hash;
import de.marcschuler.onyxserver.data.file.PreviewFormat;
import de.marcschuler.onyxserver.error.FilePreviewException;
import jakarta.validation.constraints.NotNull;
import lombok.extern.slf4j.Slf4j;
import net.coobird.thumbnailator.Thumbnails;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.io.IOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A {@link StorageService} that can additionally generate image previews.
 * Previews are generated on first access and cached in a separate directory.
 */
@Slf4j
public class PreviewCachedStorageService extends StorageService {

    @NotNull
    private final Path previewBasePath;

    public PreviewCachedStorageService(@NotNull Path basePath, boolean persistent, @NotNull Path previewBasePath) {
        super(basePath, persistent);
        this.previewBasePath = previewBasePath;
    }

    public ResponseEntity<byte[]> buildPreviewResponse(File file, PreviewFormat format) {
        byte[] content = getPreviewContent(file, format);

        var disposition = ContentDisposition.attachment()
                .filename(file.getFilename() + "_preview_" + format.name() + "." + format.getFormat())
                .build();
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_JPEG)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentLength(content.length)
                .body(content);
    }

    public byte[] getPreviewContent(File file, PreviewFormat format) {
        if (!isImageType(MediaType.parseMediaType(file.getContentType()))) {
            throw new FilePreviewException("File is not an image, could not generate preview");
        }
        var previewPath = previewFilePath(file.getHash(), format);
        if (!Files.exists(previewPath)) {
            synchronized (this) {
                if (!Files.exists(previewPath)) {
                    log.info("Creating preview of {} at {}@{}:{}", file.getFilename(), format.getFormat(), format.getResolution(), format.getQuality());
                    try {
                        Files.createDirectories(previewPath.getParent());
                        try (var in = streamContent(file); var out = Files.newOutputStream(previewPath)) {
                            Thumbnails.of(in)
                                    .outputFormat(format.getFormat())
                                    .outputQuality(format.getQuality())
                                    .size(format.getResolution(), format.getResolution())
                                    .toOutputStream(out);
                        }
                    } catch (IOException e) {
                        throw new FilePreviewException("Could not generate image preview", e);
                    }
                }
            }
        }
        try {
            return Files.readAllBytes(previewPath);
        } catch (IOException e) {
            throw new FilePreviewException("Could not read image preview", e);
        }
    }

    public Path previewFilePath(Hash hash, PreviewFormat format) {
        return hashDirectory(previewBasePath, hash).resolve(format.name() + "." + format.getFormat());
    }

    /**
     * Deletes the stored data and all previews of a hash
     */
    @Override
    public void delete(Hash hash) throws IOException {
        super.delete(hash);
        var previewDirectory = hashDirectory(previewBasePath, hash);
        if (!Files.exists(previewDirectory))
            return;
        for (var format : PreviewFormat.values())
            Files.deleteIfExists(previewFilePath(hash, format));
        try {
            Files.deleteIfExists(previewDirectory);
        } catch (DirectoryNotEmptyException e) {
            log.warn("Preview directory {} contains unknown files, keeping it", previewDirectory);
        }
    }

    @Override
    public void clearCache() {
        super.clearCache();

        //delete all previews
        log.info("Deleting all previews");
        deleteFileTree(previewBasePath);
    }
}
