package com.vendora.image.storage;

class UnconfiguredImageStorage implements ImageStorage {

    @Override
    public boolean configured() {
        return false;
    }

    @Override
    public String cloudName() {
        return null;
    }

    @Override
    public UploadResult upload(byte[] content, UploadSpec spec) {
        throw notConfigured();
    }

    @Override
    public void destroy(String publicId, String type) {
        throw notConfigured();
    }

    @Override
    public byte[] downloadPrivate(String publicId, String format) {
        throw notConfigured();
    }

    @Override
    public long countMisplaced(String env, boolean authenticatedUnderPublic) {
        throw notConfigured();
    }

    private static ImageStorageException notConfigured() {
        return new ImageStorageException("CLOUDINARY_URL is not set");
    }
}
