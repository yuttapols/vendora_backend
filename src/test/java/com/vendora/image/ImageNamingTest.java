package com.vendora.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.vendora.image.model.ImageKind;
import com.vendora.image.service.ImageFolders;
import com.vendora.image.service.ImageUrls;
import org.junit.jupiter.api.Test;

class ImageNamingTest {

    @Test
    void folders_perEnvKindAndCompany() {
        assertThat(ImageFolders.of("dev", ImageKind.LOGO, 7)).isEqualTo("vendora/dev/public/7/logo");
        assertThat(ImageFolders.of("sit", ImageKind.PRODUCT, 12)).isEqualTo("vendora/sit/public/12/products");
        assertThat(ImageFolders.of("prod", ImageKind.SLIP, 3)).isEqualTo("vendora/prod/private/3/slips");
        assertThatThrownBy(() -> ImageFolders.of("test", ImageKind.LOGO, 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void kinds_haveFixedPresetAndType() {
        assertThat(ImageKind.LOGO.preset()).isEqualTo("vendora_logo");
        assertThat(ImageKind.LOGO.deliveryType()).isEqualTo("upload");
        assertThat(ImageKind.PRODUCT.preset()).isEqualTo("vendora_product");
        assertThat(ImageKind.PRODUCT.deliveryType()).isEqualTo("upload");
        assertThat(ImageKind.SLIP.preset()).isEqualTo("vendora_slip");
        assertThat(ImageKind.SLIP.deliveryType()).isEqualTo("authenticated");
    }

    @Test
    void deliveryUrls() {
        ImageUrls urls = new ImageUrls("h59hgoqv");
        String base = "https://res.cloudinary.com/h59hgoqv/image/upload/";
        assertThat(urls.logo("abc123", 1700000000L)).isEqualTo(base + "f_auto/q_auto/v1700000000/abc123");
        assertThat(urls.receiptLogo("abc123", 1700000000L)).isEqualTo(base + "t_logo_receipt/v1700000000/abc123.png");
        assertThat(urls.product("p9", 42L, 800)).isEqualTo(base + "t_product_800/f_auto/q_auto/v42/p9");
        assertThatThrownBy(() -> urls.product("p9", 42L, 500)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void deliveryUrls_nullWhenStorageNotConfigured() {
        assertThat(new ImageUrls(null).logo("abc", 1L)).isNull();
    }
}
