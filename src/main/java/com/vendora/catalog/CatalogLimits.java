package com.vendora.catalog;

// Live rows per shop (fix-plan-B §1, security-B H1). V12 triggers hold the same numbers: changing one needs a new
// migration as well (CatalogLimitsTest T5 fails when they differ).
public final class CatalogLimits {

    public static final int MAX_CATEGORIES = 50;
    public static final int MAX_PRODUCTS = 300;
    public static final int MAX_OPTION_GROUPS = 1_000;
    public static final int MAX_OPTIONS = 3_000;
    // Above the largest menu the limits allow (~1.7 MB); only reached when a limit was bypassed.
    public static final int MENU_MAX_CACHE_BYTES = 2 * 1024 * 1024;

    private CatalogLimits() {}
}
