package com.vendora.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.InvalidFieldsException;
import com.vendora.image.model.ImageKind;
import com.vendora.image.service.ImageLimits;
import com.vendora.image.service.ImageValidator;
import com.vendora.image.service.ValidImage;
import com.vendora.support.TestImages;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class ImageValidatorTest {

    private static final int MB = 1024 * 1024;

    private final ImageValidator validator = new ImageValidator(new ImageLimits(5 * MB, 5 * MB, 2 * MB));

    @Test
    void acceptsJpegPngWebp_bySignature() {
        assertThat(validator
                        .validate(ImageKind.LOGO, file(TestImages.jpeg(100), "image/jpeg"))
                        .format())
                .isEqualTo("jpg");
        assertThat(validator
                        .validate(ImageKind.PRODUCT, file(TestImages.png(100), "image/png"))
                        .format())
                .isEqualTo("png");
        ValidImage webp = validator.validate(ImageKind.SLIP, file(TestImages.webp(100), "image/webp"));
        assertThat(webp.format()).isEqualTo("webp");
        assertThat(webp.bytes()).hasSize(100);
    }

    @Test
    void rejectsGifAndFakeContentType() {
        assertThatThrownBy(() -> validator.validate(ImageKind.LOGO, file(TestImages.gif(100), "image/gif")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.UNSUPPORTED_FILE_TYPE);
        byte[] script = "<?php echo 'x'; ?>".getBytes();
        assertThatThrownBy(() -> validator.validate(ImageKind.LOGO, file(script, "image/png")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.UNSUPPORTED_FILE_TYPE);
        byte[] riffNotWebp = TestImages.webp(100);
        riffNotWebp[8] = 'A';
        assertThatThrownBy(() -> validator.validate(ImageKind.LOGO, file(riffNotWebp, "image/webp")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.UNSUPPORTED_FILE_TYPE);
    }

    @Test
    void sizeLimitPerKind() {
        assertThat(validator.validate(ImageKind.LOGO, file(TestImages.jpeg(5 * MB), "image/jpeg")))
                .isNotNull();
        assertThatThrownBy(() -> validator.validate(ImageKind.PRODUCT, file(TestImages.jpeg(5 * MB + 1), "image/jpeg")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FILE_TOO_LARGE);
        assertThat(validator.validate(ImageKind.SLIP, file(TestImages.jpeg(2 * MB), "image/jpeg")))
                .isNotNull();
        assertThatThrownBy(() -> validator.validate(ImageKind.SLIP, file(TestImages.jpeg(2 * MB + 1), "image/jpeg")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FILE_TOO_LARGE);
    }

    @Test
    void missingOrEmptyFile_isValidationError() {
        assertThatThrownBy(() -> validator.validate(ImageKind.LOGO, null)).isInstanceOf(InvalidFieldsException.class);
        assertThatThrownBy(() -> validator.validate(ImageKind.LOGO, file(new byte[0], "image/png")))
                .isInstanceOf(InvalidFieldsException.class);
    }

    private static MockMultipartFile file(byte[] bytes, String contentType) {
        return new MockMultipartFile("file", "photo.jpg", contentType, bytes);
    }
}
