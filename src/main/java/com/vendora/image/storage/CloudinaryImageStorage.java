package com.vendora.image.storage;

import com.cloudinary.Cloudinary;
import com.cloudinary.Transformation;
import com.cloudinary.Uploader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;

public class CloudinaryImageStorage implements ImageStorage {

    private static final int TIMEOUT_SECONDS = 20;
    private static final long DOWNLOAD_TTL_SECONDS = 60;

    private final Cloudinary cloudinary;
    private final Uploader uploader;
    private final Clock clock;
    private final HttpClient http =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public CloudinaryImageStorage(Cloudinary cloudinary, Clock clock) {
        this.cloudinary = cloudinary;
        this.clock = clock;
        this.cloudinary.config.secure = true;
        this.cloudinary.config.timeout = TIMEOUT_SECONDS;
        // Each uploader() call builds a new HTTP client, so keep one. It reads the timeout set above.
        this.uploader = cloudinary.uploader();
    }

    @Override
    public boolean configured() {
        return true;
    }

    @Override
    public String cloudName() {
        return cloudinary.config.cloudName;
    }

    @Override
    public UploadResult upload(byte[] content, UploadSpec spec) {
        return toResult(call("upload", () -> uploader.upload(content, uploadOptions(spec))));
    }

    @Override
    public void destroy(String publicId, String type) {
        Map<?, ?> response = call("destroy", () -> uploader.destroy(publicId, destroyOptions(type)));
        Object result = response.get("result");
        if (!"ok".equals(result) && !"not found".equals(result)) {
            throw new ImageStorageException("Cloudinary destroy answered: " + result);
        }
    }

    // The signed URL stays on the server; only the bytes go to the client.
    @Override
    public byte[] downloadPrivate(String publicId, String format) {
        HttpResponse<byte[]> response = call("download", () -> {
            String url = cloudinary.privateDownload(
                    publicId, format, downloadOptions(clock.instant().getEpochSecond()));
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(TIMEOUT_SECONDS))
                    .GET()
                    .build();
            return http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        });
        if (response.statusCode() != 200) {
            throw new ImageStorageException(
                    "Cloudinary download answered HTTP " + response.statusCode() + ", request id "
                            + response.headers().firstValue("x-request-id").orElse("-"));
        }
        return response.body();
    }

    @Override
    public long countMisplaced(String env, boolean authenticatedUnderPublic) {
        Map<?, ?> response = call(
                "search",
                () -> cloudinary
                        .search()
                        .expression(misplacedExpression(env, authenticatedUnderPublic))
                        .maxResults(1)
                        .execute());
        if (response.get("total_count") instanceof Number count) {
            return count.longValue();
        }
        throw new ImageStorageException("Cloudinary search answered without total_count");
    }

    // The transformation replaces the one in the preset: same size limit, plus removal of EXIF/GPS from the original.
    public static Map<String, Object> uploadOptions(UploadSpec spec) {
        return Map.of(
                "upload_preset", spec.preset(),
                "asset_folder", spec.assetFolder(),
                "type", spec.type(),
                "resource_type", "image",
                "transformation",
                        new Transformation<>()
                                .crop("limit")
                                .width(spec.maxEdge())
                                .height(spec.maxEdge())
                                .flags("force_strip"));
    }

    public static Map<String, Object> destroyOptions(String type) {
        return Map.of("type", type, "resource_type", "image", "invalidate", true);
    }

    public static Map<String, Object> downloadOptions(long nowEpochSecond) {
        return Map.of(
                "type", "authenticated",
                "resource_type", "image",
                "expires_at", nowEpochSecond + DOWNLOAD_TTL_SECONDS);
    }

    public static String misplacedExpression(String env, boolean authenticatedUnderPublic) {
        return authenticatedUnderPublic
                ? "asset_folder:vendora/" + env + "/public/* AND type:authenticated"
                : "asset_folder:vendora/" + env + "/private/* AND type:upload";
    }

    public static UploadResult toResult(Map<?, ?> response) {
        try {
            return new UploadResult(
                    (String) required(response, "public_id"),
                    (String) required(response, "type"),
                    (String) required(response, "asset_folder"),
                    number(response, "version").longValue(),
                    (String) required(response, "format"),
                    number(response, "bytes").longValue(),
                    number(response, "width").intValue(),
                    number(response, "height").intValue());
        } catch (ClassCastException e) {
            throw new ImageStorageException("Cloudinary upload answered with unexpected field types", e);
        }
    }

    private static Number number(Map<?, ?> response, String key) {
        return (Number) required(response, key);
    }

    private static Object required(Map<?, ?> response, String key) {
        Object value = response.get(key);
        if (value == null) {
            throw new ImageStorageException("Cloudinary upload answered without " + key);
        }
        return value;
    }

    @FunctionalInterface
    private interface Call<T> {
        T run() throws Exception;
    }

    private static <T> T call(String action, Call<T> call) {
        try {
            return call.run();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ImageStorageException("Cloudinary " + action + " interrupted", e);
        } catch (Exception e) {
            throw new ImageStorageException("Cloudinary " + action + " failed: " + e.getMessage(), e);
        }
    }
}
