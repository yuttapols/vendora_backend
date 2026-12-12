package com.vendora.image.model;

// Preset, folder and delivery type are fixed per kind. Slips are always authenticated.
public enum ImageKind {
    LOGO("vendora_logo", "upload", "public", "logo", 512),
    PRODUCT("vendora_product", "upload", "public", "products", 1600),
    SLIP("vendora_slip", "authenticated", "private", "slips", 2000);

    private final String preset;
    private final String deliveryType;
    private final String visibility;
    private final String folder;
    private final int maxEdge;

    ImageKind(String preset, String deliveryType, String visibility, String folder, int maxEdge) {
        this.preset = preset;
        this.deliveryType = deliveryType;
        this.visibility = visibility;
        this.folder = folder;
        this.maxEdge = maxEdge;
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

    public int maxEdge() {
        return maxEdge;
    }
}
