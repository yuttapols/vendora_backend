package com.vendora.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.security.PrincipalType;
import com.vendora.image.model.ImageRef;
import com.vendora.image.model.SlipContent;
import com.vendora.image.service.ImageService;
import com.vendora.image.storage.UploadSpec;
import com.vendora.support.AbstractIntegrationTest;
import com.vendora.support.FakeImageStorage.Destroyed;
import com.vendora.support.TestDataFactory;
import com.vendora.support.TestImages;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;

class ImageServiceTest extends AbstractIntegrationTest {

    @Autowired
    ImageService service;

    long a;
    long b;
    CurrentPrincipal customerA;

    @BeforeEach
    void shops() {
        a = TestDataFactory.company(jdbc, "img-a", "RETAIL_QUEUE");
        b = TestDataFactory.company(jdbc, "img-b", "RETAIL_QUEUE");
        long customer = TestDataFactory.customer(jdbc, a, "0811111111");
        customerA = new CurrentPrincipal(PrincipalType.CUSTOMER, customer, "CUSTOMER", a, 0);
    }

    @Test
    void slip_isAuthenticatedInPrivateFolder() {
        ImageRef ref = service.replaceSlip(a, customerA, jpeg(), newId -> null);

        assertThat(images.uploads)
                .containsExactly(
                        new UploadSpec("vendora_slip", "vendora/dev/private/" + a + "/slips", "authenticated", 2000));
        assertThat(jdbc.sql("SELECT kind || ':' || type || ':' || created_by_type FROM images WHERE id = :id")
                        .param("id", ref.id())
                        .query(String.class)
                        .single())
                .isEqualTo("SLIP:authenticated:CUSTOMER");
    }

    @Test
    void slip_byGuest_hasNoCreator() {
        ImageRef ref = service.replaceSlip(a, null, jpeg(), newId -> null);
        assertThat(jdbc.sql("SELECT created_by_type FROM images WHERE id = :id AND created_by IS NULL")
                        .param("id", ref.id())
                        .query(String.class)
                        .single())
                .isEqualTo("GUEST");
    }

    @Test
    void slip_returnedAsPublic_isDestroyedAndRejected() {
        images.forceType = "upload";

        assertThatThrownBy(() -> service.replaceSlip(a, customerA, jpeg(), newId -> null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.IMAGE_STORAGE_FAILED);
        assertThat(images.destroyed).extracting(Destroyed::type).containsExactly("upload");
        assertThat(jdbc.sql("SELECT count(*) FROM images").query(Long.class).single())
                .isZero();
    }

    @Test
    void product_usesProductPresetAndFolder() {
        service.replaceProductImage(a, customerA, jpeg(), newId -> null);
        assertThat(images.uploads)
                .containsExactly(
                        new UploadSpec("vendora_product", "vendora/dev/public/" + a + "/products", "upload", 1600));
    }

    @Test
    void openSlip_onlyForOwnShop() {
        byte[] bytes = TestImages.jpeg(300);
        ImageRef ref = service.replaceSlip(
                a, customerA, new MockMultipartFile("file", "s.jpg", "image/jpeg", bytes), id -> null);

        SlipContent slip = service.openSlip(a, ref.id());
        assertThat(slip.bytes()).isEqualTo(bytes);
        assertThat(slip.contentType()).isEqualTo("image/jpeg");

        assertThatThrownBy(() -> service.openSlip(b, ref.id()))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    void openSlip_ofLogo_isNotFound() {
        ImageRef logo = service.replaceLogo(a, customerA, jpeg(), id -> null);
        assertThatThrownBy(() -> service.openSlip(a, logo.id()))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    void attachFailure_discardsTheNewUpload() {
        assertThatThrownBy(() -> service.replaceLogo(a, customerA, jpeg(), id -> {
                    throw new BusinessException(ErrorCode.NOT_FOUND);
                }))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.NOT_FOUND);

        assertThat(images.destroyed).hasSize(1);
        assertThat(jdbc.sql("SELECT count(*) FROM images").query(Long.class).single())
                .isZero();
    }

    @Test
    void attachFailure_andDestroyFailure_leavesAnOrphanToRetry() {
        images.failDestroy = true;
        assertThatThrownBy(() -> service.replaceLogo(a, customerA, jpeg(), id -> {
                    throw new BusinessException(ErrorCode.NOT_FOUND);
                }))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.NOT_FOUND);
        assertThat(jdbc.sql("SELECT count(*) FROM orphan_images WHERE company_id = :a")
                        .param("a", a)
                        .query(Long.class)
                        .single())
                .isEqualTo(1);
    }

    @Test
    void storageNotConfigured_failsWithoutSaving() {
        images.configured = false;
        images.failUpload = true;
        assertThatThrownBy(() -> service.replaceLogo(a, customerA, jpeg(), id -> null))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.IMAGE_STORAGE_FAILED);
    }

    @Test
    void imageOfAnotherShop_cannotBeStoredByConstraint() {
        assertThatThrownBy(() -> jdbc.sql("""
                        INSERT INTO images (company_id, kind, public_id, type, asset_folder, version, format, bytes,
                                            width, height, created_by_type)
                        VALUES (:a, 'LOGO', 'x', 'upload', :folder, 1, 'jpg', 1, 1, 1, 'STAFF')
                        """)
                        .param("a", a)
                        .param("folder", "vendora/dev/public/" + b + "/logo")
                        .update())
                .hasMessageContaining("images");
    }

    @Test
    void shop_cannotLinkTheLogoOfAnotherShop() {
        ImageRef logoOfA = service.replaceLogo(a, customerA, jpeg(), id -> null);
        assertThatThrownBy(() -> jdbc.sql("UPDATE companies SET logo_image_id = :image WHERE id = :b")
                        .param("image", logoOfA.id())
                        .param("b", b)
                        .update())
                .hasMessageContaining("fk_companies_logo_image");
    }

    private static MockMultipartFile jpeg() {
        return new MockMultipartFile("file", "x.jpg", "image/jpeg", TestImages.jpeg(200));
    }
}
