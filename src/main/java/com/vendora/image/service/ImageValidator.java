package com.vendora.image.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.InvalidFieldsException;
import com.vendora.common.error.InvalidFieldsException.InvalidField;
import com.vendora.image.model.ImageKind;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

// Trusts the file signature only, never the file name or Content-Type.
@Component
public class ImageValidator {

    private static final int[] JPEG = {0xFF, 0xD8, 0xFF};
    private static final int[] PNG = {0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
    private static final int[] RIFF = {'R', 'I', 'F', 'F'};
    private static final int[] WEBP = {'W', 'E', 'B', 'P'};

    private final ImageLimits limits;

    public ImageValidator(ImageLimits limits) {
        this.limits = limits;
    }

    public ValidImage validate(ImageKind kind, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new InvalidFieldsException(List.of(InvalidField.required("file")));
        }
        if (file.getSize() > limits.of(kind)) {
            throw new BusinessException(ErrorCode.FILE_TOO_LARGE);
        }
        byte[] bytes = read(file);
        String format = format(bytes);
        if (format == null) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_FILE_TYPE);
        }
        return new ValidImage(bytes, format);
    }

    private static String format(byte[] bytes) {
        if (matches(bytes, 0, JPEG)) {
            return "jpg";
        }
        if (matches(bytes, 0, PNG)) {
            return "png";
        }
        return matches(bytes, 0, RIFF) && matches(bytes, 8, WEBP) ? "webp" : null;
    }

    private static boolean matches(byte[] bytes, int offset, int[] signature) {
        if (bytes.length < offset + signature.length) {
            return false;
        }
        for (int i = 0; i < signature.length; i++) {
            if ((bytes[offset + i] & 0xFF) != signature[i]) {
                return false;
            }
        }
        return true;
    }

    private static byte[] read(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
