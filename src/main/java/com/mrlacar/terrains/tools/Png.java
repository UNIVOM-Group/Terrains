package com.mrlacar.terrains.tools;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/** Minimal 24-bit RGB PNG writer, so the tools need neither AWT nor the client's image classes. */
final class Png {
    private static final byte[] SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    private Png() {
    }

    /** Writes {@code rgb} (0xRRGGBB, row by row) scaled up by an integer {@code scale}. */
    static void write(Path file, int width, int height, int[] rgb, int scale) throws IOException {
        int outWidth = width * scale;
        int outHeight = height * scale;
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (DeflaterOutputStream deflate = new DeflaterOutputStream(compressed, new Deflater(6), 1 << 16)) {
            byte[] line = new byte[1 + outWidth * 3];
            for (int y = 0; y < outHeight; y++) {
                int row = (y / scale) * width;
                line[0] = 0;
                for (int x = 0; x < outWidth; x++) {
                    int color = rgb[row + x / scale];
                    int at = 1 + x * 3;
                    line[at] = (byte) (color >> 16);
                    line[at + 1] = (byte) (color >> 8);
                    line[at + 2] = (byte) color;
                }
                deflate.write(line);
            }
        }
        ByteBuffer header = ByteBuffer.allocate(13);
        header.putInt(outWidth).putInt(outHeight).put((byte) 8).put((byte) 2).put((byte) 0).put((byte) 0).put((byte) 0);
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(file)))) {
            out.write(SIGNATURE);
            chunk(out, "IHDR", header.array());
            chunk(out, "IDAT", compressed.toByteArray());
            chunk(out, "IEND", new byte[0]);
        }
    }

    private static void chunk(DataOutputStream out, String type, byte[] data) throws IOException {
        byte[] name = type.getBytes(StandardCharsets.US_ASCII);
        CRC32 crc = new CRC32();
        crc.update(name);
        crc.update(data);
        out.writeInt(data.length);
        out.write(name);
        out.write(data);
        out.writeInt((int) crc.getValue());
    }
}
