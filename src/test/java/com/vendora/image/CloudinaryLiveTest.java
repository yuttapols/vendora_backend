package com.vendora.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cloudinary.Cloudinary;
import com.vendora.image.model.ImageKind;
import com.vendora.image.service.ImageFolders;
import com.vendora.image.storage.CloudinaryImageStorage;
import com.vendora.image.storage.ImageStorageException;
import com.vendora.image.storage.UploadResult;
import com.vendora.image.storage.UploadSpec;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

// Calls the real Cloudinary account, in vendora/dev/*/0 only, and deletes what it uploads. Run by hand:
// CLOUDINARY_LIVE_TEST=true CLOUDINARY_URL=... ./mvnw test -Dtest=CloudinaryLiveTest
@EnabledIfEnvironmentVariable(named = "CLOUDINARY_LIVE_TEST", matches = "true")
class CloudinaryLiveTest {

    private static final byte[] EXIF_MARKER = {'E', 'x', 'i', 'f', 0, 0};

    private final Cloudinary cloudinary = new Cloudinary(System.getenv("CLOUDINARY_URL"));
    private final CloudinaryImageStorage storage = new CloudinaryImageStorage(cloudinary, Clock.systemUTC());

    @ParameterizedTest
    @EnumSource(ImageKind.class)
    void upload_landsInTheRightFolderAndType(ImageKind kind) throws Exception {
        UploadSpec spec = new UploadSpec(kind.preset(), ImageFolders.of("dev", kind, 0), kind.deliveryType());
        UploadResult result = storage.upload(jpegWithGps(), spec);
        try {
            assertThat(result.type()).isEqualTo(spec.type());
            assertThat(result.assetFolder()).isEqualTo(spec.assetFolder());
        } finally {
            storage.destroy(result.publicId(), result.type());
        }
    }

    @Test
    void slip_isPrivate_hasNoExif_andIsGoneAfterDestroy() throws Exception {
        UploadSpec spec = new UploadSpec("vendora_slip", "vendora/dev/private/0/slips", "authenticated");
        byte[] photo = jpegWithGps();
        assertThat(contains(photo, EXIF_MARKER)).isTrue();
        UploadResult slip = storage.upload(photo, spec);
        try {
            assertThat(contains(storage.downloadPrivate(slip.publicId(), slip.format()), EXIF_MARKER))
                    .isFalse();
            for (String type : new String[] {"authenticated", "upload"}) {
                String url = "https://res.cloudinary.com/" + storage.cloudName() + "/image/" + type + "/v"
                        + slip.version() + "/" + slip.publicId() + "." + slip.format();
                int status = HttpClient.newHttpClient()
                        .send(HttpRequest.newBuilder(URI.create(url)).build(), HttpResponse.BodyHandlers.discarding())
                        .statusCode();
                assertThat(status).as(type).isIn(401, 404);
            }
        } finally {
            storage.destroy(slip.publicId(), slip.type());
        }
        assertThatThrownBy(() -> storage.downloadPrivate(slip.publicId(), slip.format()))
                .isInstanceOf(ImageStorageException.class);
    }

    @Test
    void privacyAudit_findsNothingMisplaced() {
        assertThat(storage.countMisplaced("dev", true)).isZero();
        assertThat(storage.countMisplaced("dev", false)).isZero();
    }

    // A real JPEG with an APP1/EXIF block holding a GPS directory.
    private static byte[] jpegWithGps() throws Exception {
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(64, 48, BufferedImage.TYPE_INT_RGB), "jpg", jpeg);
        byte[] tiff = {
            'I',
            'I',
            42,
            0,
            8,
            0,
            0,
            0,
            1,
            0,
            0x25,
            (byte) 0x88,
            4,
            0,
            1,
            0,
            0,
            0,
            26,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            1,
            0,
            1,
            0,
            2,
            0,
            2,
            0,
            0,
            0,
            'N',
            0,
            0,
            0,
            0,
            0,
            0,
            0
        };
        int length = 2 + EXIF_MARKER.length + tiff.length;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(jpeg.toByteArray(), 0, 2);
        out.write(new byte[] {(byte) 0xFF, (byte) 0xE1, (byte) (length >> 8), (byte) length});
        out.write(EXIF_MARKER);
        out.write(tiff);
        out.write(jpeg.toByteArray(), 2, jpeg.size() - 2);
        return out.toByteArray();
    }

    private static boolean contains(byte[] haystack, byte[] needle) {
        return new String(haystack, StandardCharsets.ISO_8859_1)
                .contains(new String(needle, StandardCharsets.ISO_8859_1));
    }
}
