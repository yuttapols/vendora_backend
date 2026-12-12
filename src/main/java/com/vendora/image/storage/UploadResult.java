package com.vendora.image.storage;

public record UploadResult(
        String publicId,
        String type,
        String assetFolder,
        long version,
        String format,
        long bytes,
        int width,
        int height) {}
