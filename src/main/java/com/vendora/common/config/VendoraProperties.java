package com.vendora.common.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Duration;
import java.util.List;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "vendora")
public record VendoraProperties(
        @NotBlank String baseDomain,
        @Valid @NotNull Links links,
        @Valid @NotNull Security security,
        @Valid @NotNull Images images,
        @Valid @NotNull Mail mail,
        @Valid @NotNull Outbox outbox,
        @Valid @NotNull Retention retention,
        @Valid @NotNull Cache cache) {

    public record Links(
            @NotBlank String backofficeBase, @NotBlank String storefrontBase) {}

    public record Security(
            @Valid @NotNull Jwt jwt,
            @NotBlank String guestCookieSecret,
            @Valid @NotNull Login login) {}

    public record Jwt(
            @NotBlank String currentKid,
            @NotBlank String currentSecret,
            String previousSecret,
            @NotNull Duration accessTtl,
            @NotNull Duration refreshTtlStaff,
            @NotNull Duration refreshTtlCustomer) {}

    public record Login(
            @Min(1) int maxAttempts,
            @NotNull Duration lockDuration,
            @Min(1) int ipMaxAttempts,
            @NotNull Duration ipWindow) {}

    // cloudinaryUrl is a secret: keep it out of logs and responses.
    public record Images(
            @NotBlank @Pattern(regexp = "dev|sit|prod") String env,
            String cloudinaryUrl,
            @Min(1) long logoMaxBytes,
            @Min(1) long productMaxBytes,
            @Min(1) long slipMaxBytes,
            // Upload preset of the Cloudinary account (design §8 Q13); the name must exist there before G5.
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,64}")
            String productPreset) {

        @Override
        public String toString() {
            return "Images[env=" + env + ", configured=" + (cloudinaryUrl != null && !cloudinaryUrl.isBlank()) + "]";
        }
    }

    public record Mail(@NotBlank String from) {}

    public record Outbox(
            @NotNull Duration pollInterval,
            @Min(1) int batchSize,
            @NotEmpty List<@NotNull Duration> retryDelays) {}

    // At least a day: a bare number binds as milliseconds and would wipe the tokens reuse detection needs.
    public record Retention(
            @NotNull @DurationMin(days = 1) Duration refreshTokens,
            @NotNull @DurationMin(days = 1) Duration actionTokens,
            @NotNull @DurationMin(days = 1) Duration sentMails,
            @Min(1) int batchSize) {}

    public record Cache(
            @NotNull Duration menuTtl,
            @NotNull Duration companyStatusTtl,
            @NotNull Duration slugTtl,
            @NotNull Duration tokenVersionTtl) {}
}
