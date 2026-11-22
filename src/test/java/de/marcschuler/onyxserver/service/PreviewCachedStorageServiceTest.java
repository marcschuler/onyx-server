package de.marcschuler.onyxserver.service;

import de.marcschuler.onyxserver.data.file.File;
import de.marcschuler.onyxserver.data.file.Hash;
import de.marcschuler.onyxserver.data.file.PreviewFormat;
import de.marcschuler.onyxserver.error.FilePreviewException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PreviewCachedStorageServiceTest {

    private Path cacheBasePath;
    private PreviewCachedStorageService storageService;

    @BeforeEach
    void setUp() throws IOException {
        var basePath = Files.createTempDirectory("storage-test");
        cacheBasePath = Files.createTempDirectory("cache-test");
        storageService = new PreviewCachedStorageService(basePath, true, cacheBasePath);
    }

    private File storeFile(byte[] content, String contentType) throws IOException {
        var hash = new Hash(Hash.HashType.SHA_256, storageService.hash(content));
        storageService.writeFile(hash, content);
        var file = new File();
        file.setId(UUID.randomUUID());
        file.setFilename("image.png");
        file.setContentType(contentType);
        file.setSize(content.length);
        file.setHash(hash);
        file.setCreated(Instant.now());
        return file;
    }

    @Test
    void previewFilePath_isBelowCacheDirectory() {
        var hashValue = "abcd1234567890abcdef1234567890abcdef1234567890abcdef1234567890ab";
        var hash = new Hash(Hash.HashType.SHA_256, hashValue);

        var path = storageService.previewFilePath(hash, PreviewFormat.J64);

        assertEquals(cacheBasePath.resolve("sha256-ab").resolve(hashValue).resolve("J64.jpg"), path);
    }

    @Test
    void getPreviewContent_generatesAndCachesScaledPreview() throws IOException {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(500, 250, BufferedImage.TYPE_INT_RGB), "png", out);
        var file = storeFile(out.toByteArray(), "image/png");

        var preview = storageService.getPreviewContent(file, PreviewFormat.J64);

        assertTrue(Files.exists(storageService.previewFilePath(file.getHash(), PreviewFormat.J64)));
        var image = ImageIO.read(new ByteArrayInputStream(preview));
        assertEquals(64, image.getWidth());
        assertEquals(32, image.getHeight());
    }

    @Test
    void getPreviewContent_rejectsNonImages() throws IOException {
        var file = storeFile("not an image".getBytes(), "text/plain");

        assertThrows(FilePreviewException.class, () -> storageService.getPreviewContent(file, PreviewFormat.J64));
    }
}
