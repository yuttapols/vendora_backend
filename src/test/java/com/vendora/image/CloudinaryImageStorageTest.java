package com.vendora.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.vendora.image.storage.CloudinaryImageStorage;
import com.vendora.image.storage.ImageStorageException;
import com.vendora.image.storage.UploadResult;
import com.vendora.image.storage.UploadSpec;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CloudinaryImageStorageTest {

    private static final UploadSpec SLIP =
            new UploadSpec("vendora_slip", "vendora/dev/private/9/slips", "authenticated");

    @Test
    void uploadOptions_carryFixedPresetFolderAndType() {
        assertThat(CloudinaryImageStorage.uploadOptions(SLIP))
                .containsEntry("upload_preset", "vendora_slip")
                .containsEntry("asset_folder", "vendora/dev/private/9/slips")
                .containsEntry("type", "authenticated")
                .containsEntry("resource_type", "image")
                .doesNotContainKeys("public_id", "folder", "overwrite");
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
