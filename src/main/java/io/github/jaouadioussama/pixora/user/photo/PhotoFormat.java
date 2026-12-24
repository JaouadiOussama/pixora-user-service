package io.github.jaouadioussama.pixora.user.photo;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** The formats we accept, told by the file's first bytes (ADR-0030, section 4, step 4). */
enum PhotoFormat {
  JPEG,
  PNG,
  WEBP;

  private static final byte[] JPEG_START = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
  private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
  private static final byte[] RIFF = "RIFF".getBytes(StandardCharsets.US_ASCII);
  private static final byte[] WEBP_NAME = "WEBP".getBytes(StandardCharsets.US_ASCII);

  static PhotoFormat of(byte[] file) {
    if (hasAt(file, 0, JPEG_START)) {
      return JPEG;
    }
    if (hasAt(file, 0, PNG_SIGNATURE)) {
      return PNG;
    }
    if (hasAt(file, 0, RIFF) && hasAt(file, 8, WEBP_NAME)) {
      return WEBP;
    }
    throw PhotoRefusals.unsupported();
  }

  /**
   * @return the bytes to give a reader (ADR-0032, section 1). A PNG has no structure check.
   */
  byte[] checkStructure(byte[] file) {
    return switch (this) {
      case JPEG -> JpegStructure.check(file);
      case PNG -> file;
      case WEBP -> WebpStructure.check(file);
    };
  }

  /** A reader of this format on these checked bytes. The caller disposes of it. */
  ImageReader reader(byte[] bytes) {
    // For JPEG, TwelveMonkeys registers its reader ahead of the JDK's.
    ImageReader reader = ImageIO.getImageReadersByFormatName(name()).next();
    reader.setInput(stream(bytes), false, true);
    return reader;
  }

  /**
   * A stream that knows its length. With the JDK's own, which doesn't, the WebP reader can refuse
   * good photos over about 22 megapixels, depending on the heap.
   */
  private static ImageInputStream stream(byte[] bytes) {
    return new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes)) {
      @Override
      public long length() {
        return bytes.length;
      }
    };
  }

  static boolean hasAt(byte[] bytes, int position, byte[] expected) {
    return bytes.length >= position + expected.length
        && Arrays.equals(bytes, position, position + expected.length, expected, 0, expected.length);
  }
}
