package com.vendora.company;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.image.storage.UploadSpec;
import com.vendora.support.AbstractIntegrationTest;
import com.vendora.support.AuthHelper;
import com.vendora.support.FakeImageStorage.Destroyed;
import com.vendora.support.TestDataFactory;
import com.vendora.support.TestImages;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.test.web.servlet.client.RestTestClient;

class LogoUploadTest extends AbstractIntegrationTest {

    private static final String BASE = "https://res.cloudinary.com/testcloud/image/upload/";

    @Autowired
    AuthHelper auth;

    long shop;
    long owner;

    @BeforeEach
    void shop() {
        shop = TestDataFactory.company(jdbc, "logo-shop", "RETAIL_QUEUE");
        TestDataFactory.shopDefaults(jdbc, shop);
        owner = TestDataFactory.staff(jdbc, shop, "owner@logo.test", "ADMIN_COMPANY");
    }

    @Test
    void upload_storesUnderShopFolder_andReturnsDeliveryUrls() {
        Map<String, Object> data =
                data(upload(owner, TestImages.png(500)).expectStatus().isOk());

        assertThat(images.uploads)
                .containsExactly(new UploadSpec("vendora_logo", "vendora/dev/public/" + shop + "/logo", "upload", 512));
        Map<String, Object> row = jdbc.sql("SELECT * FROM images").query().singleRow();
        assertThat(row)
                .containsEntry("company_id", shop)
                .containsEntry("kind", "LOGO")
                .containsEntry("type", "upload")
                .containsEntry("created_by_type", "STAFF")
                .containsEntry("created_by", owner);
        String publicId = (String) row.get("public_id");
        long version = (Long) row.get("version");
        assertThat(data.get("logoUrl")).isEqualTo(BASE + "f_auto/q_auto/v" + version + "/" + publicId);
        assertThat(data.get("receiptLogoUrl")).isEqualTo(BASE + "t_logo_receipt/v" + version + "/" + publicId + ".png");
        assertThat(jdbc.sql("SELECT logo_image_id FROM companies WHERE id = :id")
                        .param("id", shop)
                        .query(Long.class)
                        .single())
                .isEqualTo(row.get("id"));
        assertThat(jdbc.sql("SELECT detail::text FROM audit_logs WHERE action = 'SETTINGS_UPDATED'")
                        .query(String.class)
                        .single())
                .contains("logo");

        assertThat(data(get("/api/v1/admin/settings/logo", owner)).get("logoUrl"))
                .isEqualTo(data.get("logoUrl"));
        assertThat(data(http.get()
                                .uri("/api/v1/public/shops/logo-shop")
                                .exchange()
                                .expectStatus()
                                .isOk())
                        .get("logoUrl"))
                .isEqualTo(data.get("logoUrl"));
        assertThat(data(get("/api/v1/admin/onboarding", owner)).get("logoDone")).isEqualTo(true);
    }

    @Test
    void noLogo_returnsEmpty() {
        assertThat(data(get("/api/v1/admin/settings/logo", owner))).doesNotContainKey("logoUrl");
    }

    @Test
    void replace_destroysOldImageAfterCommit() {
        upload(owner, TestImages.png(500)).expectStatus().isOk();
        String first =
                jdbc.sql("SELECT public_id FROM images").query(String.class).single();

        upload(owner, TestImages.jpeg(800)).expectStatus().isOk();

        assertThat(images.destroyed).containsExactly(new Destroyed(first, "upload"));
        assertThat(jdbc.sql("SELECT count(*) FROM images").query(Long.class).single())
                .isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM orphan_images")
                        .query(Long.class)
                        .single())
                .isZero();
    }

    @Test
    void replace_whenDestroyFails_keepsOrphanForRetry() {
        upload(owner, TestImages.png(500)).expectStatus().isOk();
        String first =
                jdbc.sql("SELECT public_id FROM images").query(String.class).single();
        images.failDestroy = true;

        upload(owner, TestImages.png(600)).expectStatus().isOk();

        Map<String, Object> orphan =
                jdbc.sql("SELECT * FROM orphan_images").query().singleRow();
        assertThat(orphan)
                .containsEntry("public_id", first)
                .containsEntry("type", "upload")
                .containsEntry("company_id", shop)
                .containsEntry("attempts", 1);
        assertThat(orphan.get("last_error")).isNotNull();
    }

    @Test
    void employee_cannotUpload() {
        long staff = TestDataFactory.staff(jdbc, shop, "staff@logo.test", "EMPLOYEE");
        upload(staff, TestImages.png(500)).expectStatus().isForbidden();
        assertThat(images.uploads).isEmpty();
    }

    @Test
    void notAnImage_isRejectedBeforeUpload() {
        upload(owner, TestImages.gif(500))
                .expectStatus()
                .isEqualTo(415)
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("ER-000-009");
        assertThat(images.uploads).isEmpty();
    }

    @Test
    void missingFile_isValidationError() {
        http.post()
                .uri("/api/v1/admin/settings/logo")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + auth.staffToken(owner))
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(new MultipartBodyBuilder().build())
                .exchange()
                .expectStatus()
                .isBadRequest()
                .expectBody()
                .jsonPath("$.data.fieldErrors[0].field")
                .isEqualTo("file");
    }

    @Test
    void uploads_areLimitedPerShop() {
        for (int i = 0; i < 20; i++) {
            upload(owner, TestImages.png(60)).expectStatus().isOk();
        }
        upload(owner, TestImages.png(60)).expectStatus().isEqualTo(429);
        assertThat(images.uploads).hasSize(20);
    }

    @Test
    void brokenMultipartBody_isMalformedRequest() {
        http.post()
                .uri("/api/v1/admin/settings/logo")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + auth.staffToken(owner))
                .header(HttpHeaders.CONTENT_TYPE, "multipart/form-data; boundary=abc")
                .body("--abc\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.png\"\r\n\r\ncut off")
                .exchange()
                .expectStatus()
                .isBadRequest()
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("ER-000-002");
    }

    @Test
    void storageReturnsWrongType_destroysItAndSavesNothing() {
        images.forceType = "authenticated";

        upload(owner, TestImages.png(500))
                .expectStatus()
                .isEqualTo(503)
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("ER-000-010");

        assertThat(images.destroyed)
                .hasSize(1)
                .first()
                .extracting(Destroyed::type)
                .isEqualTo("authenticated");
        assertThat(jdbc.sql("SELECT count(*) FROM images").query(Long.class).single())
                .isZero();
    }

    @Test
    void storageDown_returns503_withoutLeakingDetails() {
        images.failUpload = true;

        String body = upload(owner, TestImages.png(500))
                .expectStatus()
                .isEqualTo(503)
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertThat(body).contains("ER-000-010").doesNotContain("fake upload failure");
        assertThat(jdbc.sql("SELECT count(*) FROM images").query(Long.class).single())
                .isZero();
    }

    private RestTestClient.ResponseSpec upload(long userId, byte[] bytes) {
        MultipartBodyBuilder body = new MultipartBodyBuilder();
        body.part("file", new ByteArrayResource(bytes) {
                    @Override
                    public String getFilename() {
                        return "logo.png";
                    }
                })
                .contentType(MediaType.IMAGE_PNG);
        return http.post()
                .uri("/api/v1/admin/settings/logo")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + auth.staffToken(userId))
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(body.build())
                .exchange();
    }

    private RestTestClient.ResponseSpec get(String uri, long userId) {
        return http.get()
                .uri(uri)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + auth.staffToken(userId))
                .exchange()
                .expectStatus()
                .isOk();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> data(RestTestClient.ResponseSpec spec) {
        Map<?, ?> body = spec.expectBody(Map.class).returnResult().getResponseBody();
        return (Map<String, Object>) body.get("data");
    }
}
