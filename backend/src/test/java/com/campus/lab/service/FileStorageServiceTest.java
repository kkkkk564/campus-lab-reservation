package com.campus.lab.service;

import com.campus.lab.common.BizException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileStorageServiceTest {

    @TempDir
    Path tempDir;

    private FileStorageService storage() {
        return new FileStorageService(tempDir.toString());
    }

    private MockMultipartFile pdf(String content) {
        return new MockMultipartFile("file", "导师同意书.pdf", "application/pdf",
                ("%PDF-1.4\n" + content).getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void saveBindsOwnerAndVerifiesSignature() {
        FileStorageService storage = storage();
        FileStorageService.StoredFile saved = storage.save(pdf("hello"), 4L);

        assertTrue(saved.key().startsWith("u4_"), "key 必须带上传者前缀");
        assertTrue(saved.key().endsWith(".pdf"));
        assertTrue(storage.ownedBy(saved.key(), 4L));
        assertFalse(storage.ownedBy(saved.key(), 5L), "其他用户不能使用该附件");
        assertTrue(storage.exists(saved.key()));
    }

    @Test
    void disguisedExecutableIsRejected() {
        FileStorageService storage = storage();
        MockMultipartFile fake = new MockMultipartFile("file", "evil.pdf", "application/pdf",
                "MZ\u0000not-a-pdf".getBytes(StandardCharsets.UTF_8));

        assertThrows(BizException.class, () -> storage.save(fake, 4L));
    }

    @Test
    void oversizedFileIsRejected() {
        FileStorageService storage = storage();
        byte[] big = new byte[10 * 1024 * 1024 + 1];
        System.arraycopy("%PDF-1.4".getBytes(StandardCharsets.UTF_8), 0, big, 0, 8);
        MockMultipartFile file = new MockMultipartFile("file", "big.pdf", "application/pdf", big);

        assertThrows(BizException.class, () -> storage.save(file, 4L));
    }

    @Test
    void cleanupRemovesOnlyOldUnreferencedFiles() throws Exception {
        FileStorageService storage = storage();
        FileStorageService.StoredFile kept = storage.save(pdf("kept"), 4L);

        Path referenced = tempDir.resolve(kept.key());
        Files.setLastModifiedTime(referenced, FileTime.from(Instant.now().minusSeconds(3 * 24 * 3600)));

        Path oldOrphan = tempDir.resolve("orphan-old.pdf");
        Files.writeString(oldOrphan, "%PDF-1.4 old");
        Files.setLastModifiedTime(oldOrphan, FileTime.from(Instant.now().minusSeconds(3 * 24 * 3600)));

        Path newOrphan = tempDir.resolve("orphan-new.pdf");
        Files.writeString(newOrphan, "%PDF-1.4 new");

        int removed = storage.cleanupOrphans(Set.of(kept.key()), 24L * 3600 * 1000);

        assertEquals(1, removed);
        assertTrue(Files.exists(referenced), "被引用的文件不能删");
        assertFalse(Files.exists(oldOrphan), "超过保留期的孤儿应被删除");
        assertTrue(Files.exists(newOrphan), "保留期内的文件不能删");
    }

    @Test
    void rejectsPathTraversalKey() {
        FileStorageService storage = storage();
        assertFalse(storage.exists("../etc/passwd"));
        assertFalse(storage.ownedBy("u4_../../etc/passwd", 4L));
        assertTrue(storage.cleanupOrphans(List.of(), 0) >= 0);
    }
}
