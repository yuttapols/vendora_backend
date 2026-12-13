package com.vendora.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.image.storage.UploadSpec;
import com.vendora.support.CatalogTestSupport;
import com.vendora.support.FakeImageStorage.Destroyed;
import com.vendora.support.TestImages;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.test.web.servlet.client.RestTestClient;

// Task 2.4 / BR-P6: product images go to Cloudinary the same way as the logo (design §4).
class ProductImageTest extends CatalogTestSupport {

    static final String BASE = "https://res.cloudinary.com/testcloud/image/upload/";
    static final int FIVE_MB = 5 * 1024 * 1024;

    long drinks;
    long latte;

    @BeforeEach
    void products() {
        drinks = category(shopA, "Drinks");
        latte = product(shopA, drinks, "Latte");
    }

    @Test
    void brP6_jpeg_isStoredUnderShopFolder_andReturns1200And400Urls() {
        int versionBefore = version(latte);
        String menuBefore = menuVersion(shopA);

        Map<String, Object> data = data(upload(ownerA, latte, TestImages.jpeg(800), "latte.jpg"));

        assertThat(images.uploads)
                .containsExactly(
                        new UploadSpec("vendora_product", "vendora/dev/public/" + shopA + "/products", "upload", 1600));
        Map<String, Object> row = jdbc.sql("SELECT * FROM images").query().singleRow();
        assertThat(row)
                .containsEntry("company_id", shopA)
                .containsEntry("kind", "PRODUCT")
                .containsEntry("type", "upload")
                .containsEntry("created_by_type", "STAFF")
                .containsEntry("created_by", ownerAId);
        String publicId = (String) row.get("public_id");
        long v = (Long) row.get("version");
        String imageUrl = BASE + "t_product_1200/f_auto/q_auto/v" + v + "/" + publicId;
        String thumbnailUrl = BASE + "t_product_400/f_auto/q_auto/v" + v + "/" + publicId;
        assertThat(data)
                .containsEntry("imageUrl", imageUrl)
                .containsEntry("thumbnailUrl", thumbnailUrl)
                .containsEntry("version", versionBefore + 1);
        assertThat(jdbc.sql("SELECT image_id FROM products WHERE id = :id")
                        .param("id", latte)
                        .query(Long.class)
                        .single())
                .isEqualTo(row.get("id"));
        assertThat(menuVersion(shopA)).isNotEqualTo(menuBefore);

        Map<String, Object> product = data(call(HttpMethod.GET, employeeA, "/admin/catalog/products/" + latte, null));
        assertThat(product).containsEntry("imageUrl", imageUrl).containsEntry("thumbnailUrl", thumbnailUrl);
        Map<String, Object> listed = items(data(call(HttpMethod.GET, ownerA, "/admin/catalog/products", null)))
                .getFirst();
        assertThat(listed).containsEntry("imageUrl", imageUrl).containsEntry("thumbnailUrl", thumbnailUrl);
    }

    @Test
    void brP6_pngAndWebp_areAccepted() {
        upload(ownerA, latte, TestImages.png(300), "a.png").expectStatus().isOk();
        upload(ownerA, latte, TestImages.webp(300), "a.webp").expectStatus().isOk();
        assertThat(images.uploads).hasSize(2);
    }

    @Test
    void brP6_stockList_showsThumbnail() {
        jdbc.sql("UPDATE products SET track_stock = TRUE WHERE id = :id")
                .param("id", latte)
                .update();
        String thumbnail = (String)
                data(upload(ownerA, latte, TestImages.jpeg(300), "a.jpg")).get("thumbnailUrl");

        Map<String, Object> row = items(data(call(HttpMethod.GET, employeeA, "/admin/stock", null)))
                .getFirst();

        assertThat(row).containsEntry("thumbnailUrl", thumbnail);
    }

    @Test
    void brP6_pdfNamedJpg_isUnsupported_andNothingIsUploaded() {
        byte[] pdf = "%PDF-1.7 not an image".getBytes(StandardCharsets.US_ASCII);
        expectError(upload(ownerA, latte, pdf, "photo.jpg"), 415, "ER-000-009");
        expectError(upload(ownerA, latte, TestImages.gif(300), "photo.jpg"), 415, "ER-000-009");
        assertThat(images.uploads).isEmpty();
    }

    @Test
    void brP6_over5Mb_isTooLarge_andNothingIsUploaded() {
        expectError(upload(ownerA, latte, TestImages.jpeg(FIVE_MB + 1), "big.jpg"), 413, "ER-000-008");
        assertThat(images.uploads).isEmpty();
    }

    @Test
    void brP6_exactly5Mb_isAccepted() {
        upload(ownerA, latte, TestImages.jpeg(FIVE_MB), "max.jpg")
                .expectStatus()
                .isOk();
        assertThat(images.uploads).hasSize(1);
    }

    @Test
    void missingFile_isValidationError() {
        http.post()
                .uri("/api/v1/admin/catalog/products/" + latte + "/image")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerA)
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
    void productOfOtherShop_notFound_andStorageNeverCalled() {
        long ofB = product(shopB, category(shopB, "B"), "B latte");
        expectError(upload(ownerA, ofB, TestImages.jpeg(300), "a.jpg"), 404, "ER-000-004");
        assertThat(images.uploads).isEmpty();
        assertThat(count("images")).isZero();
    }

    @Test
    void deletedProduct_notFound_andStorageNeverCalled() {
        jdbc.sql("UPDATE products SET deleted_at = now() WHERE id = :id")
                .param("id", latte)
                .update();
        expectError(upload(ownerA, latte, TestImages.jpeg(300), "a.jpg"), 404, "ER-000-004");
        assertThat(images.uploads).isEmpty();
    }

    @Test
    void employee_isForbidden_andStorageNeverCalled() {
        upload(employeeA, latte, TestImages.jpeg(300), "a.jpg").expectStatus().isForbidden();
        assertThat(images.uploads).isEmpty();
    }

    // design §4 step 3: the product can disappear while the file is on its way to Cloudinary.
    @Test
    void productDeletedDuringUpload_notFound_andUploadedFileIsDiscarded() {
        images.duringUpload = () -> jdbc.sql("UPDATE products SET deleted_at = now() WHERE id = :id")
                .param("id", latte)
                .update();

        expectError(upload(ownerA, latte, TestImages.jpeg(300), "a.jpg"), 404, "ER-000-004");

        assertThat(images.uploads).hasSize(1);
        assertThat(images.destroyed).hasSize(1);
        assertThat(count("images")).isZero();
    }

    @Test
    void replace_destroysOldFileAfterCommit() {
        upload(ownerA, latte, TestImages.jpeg(300), "a.jpg").expectStatus().isOk();
        String first =
                jdbc.sql("SELECT public_id FROM images").query(String.class).single();

        upload(ownerA, latte, TestImages.png(300), "b.png").expectStatus().isOk();

        assertThat(images.destroyed).containsExactly(new Destroyed(first, "upload"));
        assertThat(count("images")).isEqualTo(1);
        assertThat(count("orphan_images")).isZero();
    }

    @Test
    void replace_whenDestroyFails_keepsOrphanForRetry() {
        upload(ownerA, latte, TestImages.jpeg(300), "a.jpg").expectStatus().isOk();
        String first =
                jdbc.sql("SELECT public_id FROM images").query(String.class).single();
        images.failDestroy = true;

        upload(ownerA, latte, TestImages.jpeg(400), "b.jpg").expectStatus().isOk();

        assertThat(jdbc.sql("SELECT public_id FROM orphan_images")
                        .query(String.class)
                        .single())
                .isEqualTo(first);
    }

    // design §2.2 #11: delete releases the image and queues the file for deletion after the commit.
    @Test
    void brP5_deleteProduct_releasesImage() {
        upload(ownerA, latte, TestImages.jpeg(300), "a.jpg").expectStatus().isOk();
        String publicId =
                jdbc.sql("SELECT public_id FROM images").query(String.class).single();

        ok(call(HttpMethod.DELETE, ownerA, "/admin/catalog/products/" + latte, null));

        assertThat(count("products WHERE id = " + latte + " AND image_id IS NULL AND deleted_at IS NOT NULL"))
                .isEqualTo(1);
        assertThat(count("images")).isZero();
        assertThat(jdbc.sql("SELECT public_id || ':' || type || ':' || company_id FROM orphan_images")
                        .query(String.class)
                        .single())
                .isEqualTo(publicId + ":upload:" + shopA);
    }

    @Test
    void brP5_bulkDelete_releasesEveryImage() {
        long mocha = product(shopA, drinks, "Mocha");
        long tea = product(shopA, drinks, "Tea");
        upload(ownerA, latte, TestImages.jpeg(300), "a.jpg").expectStatus().isOk();
        upload(ownerA, mocha, TestImages.jpeg(300), "b.jpg").expectStatus().isOk();

        ok(call(
                HttpMethod.POST,
                ownerA,
                "/admin/catalog/products/bulk",
                Map.of("ids", List.of(latte, mocha, tea), "action", "DELETE")));

        assertThat(count("products WHERE image_id IS NOT NULL")).isZero();
        assertThat(count("images")).isZero();
        assertThat(count("orphan_images WHERE company_id = " + shopA)).isEqualTo(2);
    }

    @Test
    void bulkDeactivate_keepsImages() {
        upload(ownerA, latte, TestImages.jpeg(300), "a.jpg").expectStatus().isOk();
        ok(call(
                HttpMethod.POST,
                ownerA,
                "/admin/catalog/products/bulk",
                Map.of("ids", List.of(latte), "action", "DEACTIVATE")));
        assertThat(count("products WHERE image_id IS NOT NULL")).isEqualTo(1);
        assertThat(count("orphan_images")).isZero();
    }

    @Test
    void storageNotConfigured_isImageStorageFailed() {
        images.failUpload = true;
        expectError(upload(ownerA, latte, TestImages.jpeg(300), "a.jpg"), 503, "ER-000-010");
        assertThat(count("images")).isZero();
        assertThat(count("products WHERE image_id IS NOT NULL")).isZero();
    }

    @Test
    void uploads_areLimitedTo120PerHourPerShop() {
        for (int i = 0; i < 120; i++) {
            upload(ownerA, latte, TestImages.jpeg(10), "a.jpg").expectStatus().isOk();
        }
        expectError(upload(ownerA, latte, TestImages.jpeg(10), "a.jpg"), 429, "ER-000-007");
        assertThat(images.uploads).hasSize(120);
    }

    private RestTestClient.ResponseSpec upload(String token, long productId, byte[] bytes, String name) {
        MultipartBodyBuilder body = new MultipartBodyBuilder();
        body.part("file", new ByteArrayResource(bytes) {
                    @Override
                    public String getFilename() {
                        return name;
                    }
                })
                .contentType(MediaType.IMAGE_JPEG);
        return http.post()
                .uri("/api/v1/admin/catalog/products/" + productId + "/image")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(body.build())
                .exchange();
    }

    private int version(long productId) {
        return jdbc.sql("SELECT version FROM products WHERE id = :id")
                .param("id", productId)
                .query(Integer.class)
                .single();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> items(Map<String, Object> page) {
        return (List<Map<String, Object>>) page.get("items");
    }
}
