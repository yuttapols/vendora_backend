package com.vendora.image.service;

import com.vendora.image.model.ImageKind;

public record ImageLimits(long logo, long product, long slip) {

    long of(ImageKind kind) {
        return switch (kind) {
            case LOGO -> logo;
            case PRODUCT -> product;
            case SLIP -> slip;
        };
    }
}
