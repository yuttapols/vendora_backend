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
        UploadSpec spec =
                new UploadSpec(kind.preset(), ImageFolders.of("dev", kind, 0), kind.deliveryType(), kind.maxEdge());
        UploadResult result = storage.upload(jpegWithGps(), spec);
        try {
            assertThat(result.type()).isEqualTo(spec.type());
            assertThat(result.assetFolder()).isEqualTo(spec.assetFolder());
            byte[] original = kind == ImageKind.SLIP
                    ? storage.downloadPrivate(result.publicId(), result.format())
                    : get(url(result, "upload")).body();
            assertThat(contains(original, EXIF_MARKER)).as("EXIF kept").isFalse();
            // Orientation 6 = portrait phone photo: the pixels must be turned before the tag is dropped.
            assertThat(result.width()).isEqualTo(48);
            assertThat(result.height()).isEqualTo(64);
        } finally {
            storage.destroy(result.publicId(), result.type());
        }
    }

    @Test
    void slip_isPrivate_hasNoExif_andIsGoneAfterDestroy() throws Exception {
        UploadSpec spec = new UploadSpec("vendora_slip", "vendora/dev/private/0/slips", "authenticated", 2000);
        byte[] photo = jpegWithGps();
        assertThat(contains(photo, EXIF_MARKER)).isTrue();
        UploadResult slip = storage.upload(photo, spec);
        try {
            assertThat(contains(storage.downloadPrivate(slip.publicId(), slip.format()), EXIF_MARKER))
                    .isFalse();
            for (String type : new String[] {"authenticated", "upload"}) {
                int status = get(url(slip, type)).statusCode();
                assertThat(status).as(type).isIn(401, 404);
            }
        } finally {
            storage.destroy(slip.publicId(), slip.type());
        }
        assertThatThrownBy(() -> storage.downloadPrivate(slip.publicId(), slip.format()))
                .isInstanceOf(ImageStorageException.class);
    }

    // A count of 0 proves nothing unless the same query can find a file. The search index lags a few seconds.
    @Test
    void privacyAuditQuery_seesFilesBelowTheFolder() throws Exception {
        UploadResult logo = storage.upload(
                jpegWithGps(), new UploadSpec("vendora_logo", "vendora/dev/public/0/logo", "upload", 512));
        UploadResult slip = storage.upload(
                jpegWithGps(), new UploadSpec("vendora_slip", "vendora/dev/private/0/slips", "authenticated", 2000));
        try {
            String logos = CloudinaryImageStorage.misplacedExpression("dev", true)
                    .replace("type:authenticated", "type:upload");
            String slips = CloudinaryImageStorage.misplacedExpression("dev", false)
                    .replace("type:upload", "type:authenticated");
            long deadline = System.nanoTime() + 60_000_000_000L;
            while ((count(logos) == 0 || count(slips) == 0) && System.nanoTime() < deadline) {
                Thread.sleep(3000);
            }
            assertThat(count(logos)).as(logos).isPositive();
            assertThat(count(slips)).as(slips).isPositive();
        } finally {
            storage.destroy(logo.publicId(), logo.type());
            storage.destroy(slip.publicId(), slip.type());
        }
    }

    private long count(String expression) throws Exception {
        return ((Number) cloudinary.search().expression(expression).execute().get("total_count")).longValue();
    }

    @Test
    void privacyAudit_findsNothingMisplaced() {
        assertThat(storage.countMisplaced("dev", true)).isZero();
        assertThat(storage.countMisplaced("dev", false)).isZero();
    }

    private String url(UploadResult image, String type) {
        return "https://res.cloudinary.com/" + storage.cloudName() + "/image/" + type + "/v" + image.version() + "/"
                + image.publicId() + "." + image.format();
    }

    private static HttpResponse<byte[]> get(String url) throws Exception {
        return HttpClient.newHttpClient()
                .send(HttpRequest.newBuilder(URI.create(url)).build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    // A real JPEG with an APP1/EXIF block: orientation 6 and a GPS directory.
    private static byte[] jpegWithGps() throws Exception {
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(64, 48, BufferedImage.TYPE_INT_RGB), "jpg", jpeg);
        byte[] tiff = {
            73, 73, 42, 0, 8, 0, 0, 0, 2, 0, 18, 1, 3, 0, 1, 0, 0, 0, 6, 0, 0, 0, 37, -120, 4, 0, 1, 0, 0, 0, 38, 0, 0,
            0, 0, 0, 0, 0, 1, 0, 1, 0, 2, 0, 2, 0, 0, 0, 78, 0, 0, 0, 0, 0, 0, 0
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
