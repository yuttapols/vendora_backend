package com.vendora.image.storage;

import com.cloudinary.Cloudinary;
import com.vendora.common.config.VendoraProperties;
import com.vendora.image.service.ImageLimits;
import com.vendora.image.service.ImageUrls;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ImageStorageConfig {

    private static final Logger log = LoggerFactory.getLogger(ImageStorageConfig.class);

    @Bean
    ImageStorage imageStorage(VendoraProperties props, Clock clock) {
        String url = props.images().cloudinaryUrl();
        if (url == null || url.isBlank()) {
            log.warn("CLOUDINARY_URL is not set: image upload is disabled");
            return new UnconfiguredImageStorage();
        }
        return new CloudinaryImageStorage(new Cloudinary(url.strip()), clock);
    }

    @Bean
    ImageUrls imageUrls(ImageStorage storage) {
        return new ImageUrls(storage.cloudName());
    }

    @Bean
    ImageLimits imageLimits(VendoraProperties props) {
        VendoraProperties.Images images = props.images();
        return new ImageLimits(images.logoMaxBytes(), images.productMaxBytes(), images.slipMaxBytes());
    }
}
