package com.vendora.catalog.service;

import com.vendora.image.service.ImageService;
import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

// For modules that list products but may not depend on image (inventory). One query per call.
@Component
public class ProductThumbnails {

    private final ImageService images;

    public ProductThumbnails(ImageService images) {
        this.images = images;
    }

    // Keyed by image id; ids that are not product images of this shop are left out.
    public Map<Long, String> of(long companyId, Collection<Long> imageIds) {
        return images.productUrls(companyId, imageIds).entrySet().stream()
                .filter(e -> e.getValue().thumbnailUrl() != null)
                .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().thumbnailUrl()));
    }
}
