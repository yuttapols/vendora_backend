package com.vendora.image.model;

// Preset, folder and delivery type are fixed per kind. Slips are always authenticated.
public enum ImageKind {
    LOGO("vendora_logo", "upload", "public", "logo"),
    PRODUCT("vendora_product", "upload", "public", "products"),
    SLIP("vendora_slip", "authenticated", "private", "slips");

    private final String preset;
    private final String deliveryType;
    private final String visibility;
    private final String folder;

    ImageKind(String preset, String deliveryType, String visibility, String folder) {
        this.preset = preset;
        this.deliveryType = deliveryType;
        this.visibility = visibility;
        this.folder = folder;
    }

    public String preset() {
        return preset;
    }

    public String deliveryType() {
        return deliveryType;
    }

    public String visibility() {
        return visibility;
    }

    public String folder() {
        return folder;
    }
}
