package com.vendora.image.storage;

// Every method throws ImageStorageException on failure.
public interface ImageStorage {

    boolean configured();

    // null when not configured.
    String cloudName();

    UploadResult upload(byte[] content, UploadSpec spec);

    // Succeeds when the file is already gone.
    void destroy(String publicId, String type);

    byte[] downloadPrivate(String publicId, String format);

    // Files with the wrong delivery type for their folder; must be 0.
    long countMisplaced(String env, boolean authenticatedUnderPublic);
}
