package io.github.jaouadioussama.pixora.user.photo;

import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.bytes;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.concat;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;

/** Builds PNG files for tests, chunk by chunk. Their headers are real, their pixels are not. */
final class PngBytes {

  static final byte[] SIGNATURE = bytes(0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A);

  private PngBytes() {}

  static byte[] chunk(String name, byte[] data) {
    byte[] content = concat(name.getBytes(StandardCharsets.US_ASCII), data);
    CRC32 crc = new CRC32();
    crc.update(content);
    return concat(bigEndian(data.length), content, bigEndian((int) crc.getValue()));
  }

  /** An 8-bit RGB image of this size, with these chunks before its data. */
  static byte[] png(int width, int height, byte[]... chunks) {
    byte[] header = concat(bigEndian(width), bigEndian(height), bytes(8, 2, 0, 0, 0));
    return concat(
        SIGNATURE,
        chunk("IHDR", header),
        concat(chunks),
        chunk("IDAT", new byte[0]),
        chunk("IEND", new byte[0]));
  }

  private static byte[] bigEndian(int value) {
    return ByteBuffer.allocate(4).putInt(value).array();
  }
}
