package com.vendora.image.service;

// Links the new image to its owner row, in the same transaction. Returns the replaced image id, or null.
@FunctionalInterface
public interface ImageAttacher {

    Long attach(long newImageId);
}
