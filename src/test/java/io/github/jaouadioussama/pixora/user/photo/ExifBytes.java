package io.github.jaouadioussama.pixora.user.photo;

import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.bytes;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.concat;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.segment;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** Builds EXIF blocks for tests, and puts them where each format keeps them. */
final class ExifBytes {

  static final int ORIENTATION = 0x0112;
  static final int SHORT = 3;

  private static final byte[] PREFIX = "Exif\0\0".getBytes(StandardCharsets.US_ASCII);

  private ExifBytes() {}

  /** A big-endian TIFF block whose first directory has these entries. */
  static byte[] tiff(byte[]... entries) {
    return concat(
        bytes('M', 'M', 0, 42, 0, 0, 0, 8, entries.length >> 8, entries.length),
        concat(entries),
        new byte[4]);
  }

  static byte[] entry(int tag, int type, int count, int value) {
    return ByteBuffer.allocate(12)
        .putShort((short) tag)
        .putShort((short) type)
        .putInt(count)
        .putInt(value)
        .array();
  }

  /** A block with this orientation only. A short value sits in the first two bytes. */
  static byte[] orientation(int value) {
    return tiff(entry(ORIENTATION, SHORT, 1, value << 16));
  }

  static byte[] app1(byte[] tiff) {
    return segment(0xE1, concat(PREFIX, tiff));
  }

  static byte[] jpeg(byte[] tiff) {
    return JpegBytes.insertAfterStart(JpegBytes.photo(false), app1(tiff));
  }

  static byte[] png(byte[] tiff) {
    return PngBytes.png(8, 8, PngBytes.chunk("eXIf", tiff));
  }

  static byte[] webp(byte[] tiff) {
    return WebpBytes.webp(
        WebpBytes.vp8x(0, WebpBytes.SIDE, WebpBytes.SIDE),
        WebpBytes.image(),
        WebpBytes.chunk("EXIF", tiff));
  }
}
