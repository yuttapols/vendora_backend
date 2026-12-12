package com.vendora.support;

import java.util.Arrays;

// Smallest byte arrays that carry a real JPEG / PNG / WebP / GIF signature.
public final class TestImages {

    private TestImages() {}

    public static byte[] jpeg(int size) {
        return withHeader(size, new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0});
    }

    public static byte[] png(int size) {
        return withHeader(size, new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A});
    }

    public static byte[] webp(int size) {
        return withHeader(size, new byte[] {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P'});
    }

    public static byte[] gif(int size) {
        return withHeader(size, new byte[] {'G', 'I', 'F', '8', '9', 'a'});
    }

    private static byte[] withHeader(int size, byte[] header) {
        byte[] bytes = Arrays.copyOf(header, Math.max(size, header.length));
        Arrays.fill(bytes, header.length, bytes.length, (byte) 7);
        return bytes;
    }
}
