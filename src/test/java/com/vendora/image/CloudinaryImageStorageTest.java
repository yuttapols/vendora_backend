package com.vendora.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.cloudinary.Cloudinary;
import com.cloudinary.Transformation;
import com.cloudinary.Uploader;
import com.vendora.image.storage.CloudinaryImageStorage;
import com.vendora.image.storage.ImageStorageException;
import com.vendora.image.storage.UploadResult;
import com.vendora.image.storage.UploadSpec;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class CloudinaryImageStorageTest {

    private static final UploadSpec SLIP =
            new UploadSpec("vendora_slip", "vendora/dev/private/9/slips", "authenticated", 2000);

    @Test
    void uploadOptions_carryFixedPresetFolderAndType() {
        assertThat(CloudinaryImageStorage.uploadOptions(SLIP))
                .containsEntry("upload_preset", "vendora_slip")
                .containsEntry("asset_folder", "vendora/dev/private/9/slips")
                .containsEntry("type", "authenticated")
                .containsEntry("resource_type", "image")
                .doesNotContainKeys("public_id", "folder", "overwrite");
    }

    // The console presets keep EXIF (GPS); the signed call has to strip it.
    @Test
    void uploadOptions_stripMetadata() {
        assertThat(((Transformation<?>)
                                CloudinaryImageStorage.uploadOptions(SLIP).get("transformation"))
                        .generate())
                .isEqualTo("c_limit,fl_force_strip,h_2000,w_2000");
    }

    // BR-P6: product originals are capped at 1600 px and lose EXIF/GPS the same way as logos.
    @Test
    void uploadOptions_product_limitsTo1600AndStripsMetadata() {
        UploadSpec product = new UploadSpec("vendora_product", "vendora/dev/public/9/products", "upload", 1600);
        assertThat(CloudinaryImageStorage.uploadOptions(product))
                .containsEntry("upload_preset", "vendora_product")
                .containsEntry("type", "upload");
        assertThat(((Transformation<?>)
                                CloudinaryImageStorage.uploadOptions(product).get("transformation"))
                        .generate())
                .isEqualTo("c_limit,fl_force_strip,h_1600,w_1600");
    }

    // Every cloudinary.uploader() call builds an HTTP client that is never closed.
    @Test
    void reusesOneUploader() {
        AtomicInteger created = new AtomicInteger();
        Cloudinary cloudinary = new Cloudinary("cloudinary://key:secret@demo") {
            @Override
            public Uploader uploader() {
                created.incrementAndGet();
                Uploader uploader = mock(Uploader.class);
                try {
                    when(uploader.destroy(any(), any())).thenReturn(Map.of("result", "ok"));
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                return uploader;
            }
        };
        CloudinaryImageStorage storage = new CloudinaryImageStorage(cloudinary, Clock.systemUTC());
        storage.destroy("a", "upload");
        storage.destroy("b", "upload");
        assertThat(created).hasValue(1);
    }

    @Test
    void destroyOptions_invalidateCdn() {
        assertThat(CloudinaryImageStorage.destroyOptions("authenticated"))
                .containsEntry("type", "authenticated")
                .containsEntry("resource_type", "image")
                .containsEntry("invalidate", true);
    }

    @Test
    void downloadOptions_expireWithin60Seconds() {
        Map<String, Object> options = CloudinaryImageStorage.downloadOptions(1_000L);
        assertThat(options).containsEntry("type", "authenticated").containsEntry("expires_at", 1_060L);
    }

    @Test
    void uploadResult_readsCloudinaryResponse() {
        UploadResult result = CloudinaryImageStorage.toResult(Map.of(
                "public_id",
                "x1",
                "type",
                "authenticated",
                "asset_folder",
                "vendora/dev/private/9/slips",
                "version",
                1700000000,
                "format",
                "jpg",
                "bytes",
                2048,
                "width",
                800,
                "height",
                600));
        assertThat(result)
                .isEqualTo(new UploadResult(
                        "x1", "authenticated", "vendora/dev/private/9/slips", 1700000000L, "jpg", 2048, 800, 600));
    }

    @Test
    void uploadResult_missingFields_isStorageError() {
        assertThatThrownBy(() -> CloudinaryImageStorage.toResult(Map.of("error", Map.of("message", "bad"))))
                .isInstanceOf(ImageStorageException.class);
    }

    @Test
    void privacyAuditExpressions() {
        assertThat(CloudinaryImageStorage.misplacedExpression("dev", true))
                .isEqualTo("asset_folder:vendora/dev/public/* AND type:authenticated");
        assertThat(CloudinaryImageStorage.misplacedExpression("prod", false))
                .isEqualTo("asset_folder:vendora/prod/private/* AND type:upload");
    }
}
