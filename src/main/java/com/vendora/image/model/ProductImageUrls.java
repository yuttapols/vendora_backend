package com.vendora.image.model;

// imageUrl is 1200 px wide, thumbnailUrl 400 px (BR-P6). Both are null when the product has no image.
public record ProductImageUrls(String imageUrl, String thumbnailUrl) {

    public static final ProductImageUrls NONE = new ProductImageUrls(null, null);
}
