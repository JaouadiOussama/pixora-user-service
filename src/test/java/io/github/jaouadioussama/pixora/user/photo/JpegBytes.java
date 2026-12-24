package io.github.jaouadioussama.pixora.user.photo;

import java.awt.color.ColorSpace;
import java.awt.color.ICC_Profile;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

/** Builds JPEG files for tests, segment by segment. */
final class JpegBytes {

  static final byte[] SOI = bytes(0xFF, 0xD8);
  static final byte[] EOI = bytes(0xFF, 0xD9);

  private JpegBytes() {}

  static byte[] bytes(int... values) {
    byte[] result = new byte[values.length];
    for (int i = 0; i < values.length; i++) {
      result[i] = (byte) values[i];
    }
    return result;
  }

  static byte[] concat(byte[]... parts) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    for (byte[] part : parts) {
      out.writeBytes(part);
    }
    return out.toByteArray();
  }

  static byte[] repeat(byte[] part, int times) {
    byte[][] parts = new byte[times][];
    Arrays.fill(parts, part);
    return concat(parts);
  }

  static byte[] segment(int marker, byte[] payload) {
    int length = payload.length + 2;
    return concat(bytes(0xFF, marker, length >> 8, length), payload);
  }

  /** A frame header for one grey component: {@code marker} is {@code 0xC0} for a baseline JPEG. */
  static byte[] frame(int marker, int width, int height) {
    return segment(
        marker, bytes(8, height >> 8, height, width >> 8, width, 1, 1, 0x11, 0));
  }

  /** A scan with compressed data that holds a stuffed {@code FF}, a restart marker and a fill. */
  static byte[] scan() {
    return concat(
        segment(0xDA, bytes(1, 1, 0, 0, 63, 0)), bytes(0x12, 0xFF, 0x00, 0xFF, 0xD0, 0x34, 0xFF));
  }

  /** A file the structure check accepts, with these segments before its frame header. */
  static byte[] jpeg(byte[]... segments) {
    return concat(SOI, concat(segments), frame(0xC0, 8, 8), scan(), EOI);
  }

  static byte[] iccSegment(int number, int count, byte[] data) {
    return segment(
        0xE2,
        concat("ICC_PROFILE\0".getBytes(StandardCharsets.US_ASCII), bytes(number, count), data));
  }

  /** The segments of a profile split into this many chunks. */
  static byte[][] iccSegments(byte[] profile, int count) {
    List<byte[]> segments = new ArrayList<>();
    int chunk = (profile.length + count - 1) / count;
    for (int i = 0; i < count; i++) {
      int from = i * chunk;
      int to = Math.min(profile.length, from + chunk);
      segments.add(iccSegment(i + 1, count, Arrays.copyOfRange(profile, from, to)));
    }
    return segments.toArray(byte[][]::new);
  }

  static byte[] srgbProfile() {
    return ICC_Profile.getInstance(ColorSpace.CS_sRGB).getData();
  }

  static byte[] withDeclaredSize(byte[] profile, int size) {
    byte[] result = profile.clone();
    ByteBuffer.wrap(result).putInt(0, size);
    return result;
  }

  /** A small real photo, written by the JDK. */
  static byte[] photo(boolean progressive) {
    ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ImageOutputStream stream = ImageIO.createImageOutputStream(out)) {
      writer.setOutput(stream);
      ImageWriteParam param = writer.getDefaultWriteParam();
      if (progressive) {
        param.setProgressiveMode(ImageWriteParam.MODE_DEFAULT);
      }
      BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
      writer.write(null, new IIOImage(image, null, null), param);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } finally {
      writer.dispose();
    }
    return out.toByteArray();
  }

  /** The file with these segments right after its start. */
  static byte[] insertAfterStart(byte[] jpeg, byte[]... segments) {
    return concat(SOI, concat(segments), Arrays.copyOfRange(jpeg, 2, jpeg.length));
  }
}
