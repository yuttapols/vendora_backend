package com.vendora.image.service;

import java.util.Set;

// Public delivery URLs. Slips have none on purpose.
public class ImageUrls {

    private static final Set<Integer> PRODUCT_WIDTHS = Set.of(400, 800, 1200);

    private final String cloudName;

    public ImageUrls(String cloudName) {
        this.cloudName = cloudName;
    }

    public String logo(String publicId, long version) {
        return url("f_auto/q_auto", version, publicId);
    }

    // PNG in grayscale for receipt printers.
    public String receiptLogo(String publicId, long version) {
        return url("t_logo_receipt", version, publicId + ".png");
    }

    public String product(String publicId, long version, int width) {
        if (!PRODUCT_WIDTHS.contains(width)) {
            throw new IllegalArgumentException("No product transformation for width " + width);
        }
        return url("t_product_" + width + "/f_auto/q_auto", version, publicId);
    }

    private String url(String transformation, long version, String file) {
        return cloudName == null
                ? null
                : "https://res.cloudinary.com/" + cloudName + "/image/upload/" + transformation + "/v" + version + "/"
                        + file;
    }
}
