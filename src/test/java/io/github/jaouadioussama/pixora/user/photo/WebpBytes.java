package io.github.jaouadioussama.pixora.user.photo;

import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.bytes;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.concat;

import java.nio.charset.StandardCharsets;

/** Builds WebP files for tests, chunk by chunk. */
final class WebpBytes {

  static final int PROFILE = 0x20;
  static final int ALPHA = 0x10;
  static final int ANIMATION = 0x02;

  static final int SIDE = 16;

  /** A 16 × 16 red photo, written by libwebp: Java has no WebP writer. */
  private static final byte[] RED_SQUARE =
      bytes(
          0xB0, 0x01, 0x00, 0x9D, 0x01, 0x2A, 0x10, 0x00, 0x10, 0x00, 0x01, 0x40, 0x26, 0x25, 0xA0,
          0x02, 0x74, 0xBA, 0x00, 0x04, 0x30, 0x00, 0x00, 0xFE, 0xF1, 0xDC, 0x8F, 0xF8, 0x0D, 0xD7,
          0xC5, 0xB4, 0xCB, 0xFF, 0xBD, 0x82, 0xFF, 0xDD, 0x82, 0xFF, 0xDD, 0x82, 0xFF, 0x5B, 0x00,
          0x00);

  private WebpBytes() {}

  static byte[] chunk(String name, byte[] data) {
    return concat(
        name.getBytes(StandardCharsets.US_ASCII),
        little(data.length, 4),
        data,
        new byte[data.length & 1]);
  }

  /** A file whose RIFF size covers exactly these chunks. */
  static byte[] webp(byte[]... chunks) {
    byte[] body = concat(chunks);
    return concat(
        "RIFF".getBytes(StandardCharsets.US_ASCII),
        little(4 + body.length, 4),
        "WEBP".getBytes(StandardCharsets.US_ASCII),
        body);
  }

  static byte[] withRiffSize(byte[] file, int size) {
    byte[] result = file.clone();
    System.arraycopy(little(size, 4), 0, result, 4, 4);
    return result;
  }

  static byte[] vp8x(int flags, int width, int height) {
    return chunk("VP8X", concat(little(flags, 4), little(width - 1, 3), little(height - 1, 3)));
  }

  /** The lossy image chunk, a real one of 16 × 16. */
  static byte[] image() {
    return chunk("VP8 ", RED_SQUARE);
  }

  /** A lossy image chunk that only has its header. */
  static byte[] image(int width, int height) {
    return chunk(
        "VP8 ", concat(bytes(0x10, 0, 0, 0x9D, 0x01, 0x2A), little(width, 2), little(height, 2)));
  }

  static byte[] animation() {
    return chunk("ANIM", new byte[6]);
  }

  static byte[] frame(int width, int height, byte[]... chunks) {
    return chunk(
        "ANMF",
        concat(
            new byte[6], little(width - 1, 3), little(height - 1, 3), new byte[4], concat(chunks)));
  }

  private static byte[] little(int value, int length) {
    byte[] result = new byte[length];
    for (int i = 0; i < length; i++) {
      result[i] = (byte) (value >> (8 * i));
    }
    return result;
  }
}
