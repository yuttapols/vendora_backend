package com.vendora.support;

import com.vendora.image.storage.ImageStorage;
import com.vendora.image.storage.ImageStorageException;
import com.vendora.image.storage.UploadResult;
import com.vendora.image.storage.UploadSpec;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// In-memory stand-in for Cloudinary: tests never call the real service.
public class FakeImageStorage implements ImageStorage {

    public record Destroyed(String publicId, String type) {}

    public final List<UploadSpec> uploads = new ArrayList<>();
    public final List<Destroyed> destroyed = new ArrayList<>();
    private final Map<String, byte[]> stored = new HashMap<>();

    public boolean configured;
    public boolean failUpload;
    public boolean failDestroy;
    public String forceType;
    public long misplacedPublic;
    public long misplacedPrivate;
    // Runs inside upload(), after the file is "stored": lets a test change the database mid-upload.
    public Runnable duringUpload;

    public synchronized void reset() {
        uploads.clear();
        destroyed.clear();
        stored.clear();
        configured = true;
        failUpload = false;
        failDestroy = false;
        forceType = null;
        misplacedPublic = 0;
        misplacedPrivate = 0;
        duringUpload = null;
    }

    @Override
    public boolean configured() {
        return configured;
    }

    @Override
    public String cloudName() {
        return configured ? "testcloud" : null;
    }

    @Override
    public synchronized UploadResult upload(byte[] content, UploadSpec spec) {
        if (failUpload) {
            throw new ImageStorageException("fake upload failure");
        }
        uploads.add(spec);
        String publicId = UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        stored.put(publicId, content);
        if (duringUpload != null) {
            duringUpload.run();
        }
        return new UploadResult(
                publicId,
                forceType != null ? forceType : spec.type(),
                spec.assetFolder(),
                1_700_000_000L + uploads.size(),
                "jpg",
                content.length,
                640,
                480);
    }

    @Override
    public synchronized void destroy(String publicId, String type) {
        if (failDestroy) {
            throw new ImageStorageException("fake destroy failure");
        }
        destroyed.add(new Destroyed(publicId, type));
        stored.remove(publicId);
    }

    @Override
    public synchronized byte[] downloadPrivate(String publicId, String format) {
        byte[] bytes = stored.get(publicId);
        if (bytes == null) {
            throw new ImageStorageException("not found");
        }
        return bytes;
    }

    @Override
    public long countMisplaced(String env, boolean authenticatedUnderPublic) {
        return authenticatedUnderPublic ? misplacedPublic : misplacedPrivate;
    }
}
