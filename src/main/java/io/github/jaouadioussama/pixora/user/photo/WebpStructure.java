package io.github.jaouadioussama.pixora.user.photo;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.jspecify.annotations.Nullable;

/**
 * Checks a WebP's chunks on its bytes, before any Image I/O reader gets them (ADR-0032, section 1,
 * as amended by ADR-0033). What passes has exactly one lossy image, in its first frame when it is
 * animated, as big as its canvas or frame, and no lossless or transparency chunk. Only chunk names,
 * lengths and sizes are read. Bytes after the RIFF size are not looked at, as the reader doesn't.
 */
final class WebpStructure {

  private static final int FILE_HEADER_BYTES = 12;
  private static final int CHUNK_HEADER_BYTES = 8;

  private static final int VP8X_BYTES = 10;
  private static final int ANIMATION_FLAG = 0x02;
  private static final int PROFILE_FLAG = 0x20;

  /** An {@code ANMF} chunk holds the frame's position, size and timing, then its own chunks. */
  private static final int FRAME_HEADER_BYTES = 16;

  /** A {@code VP8 } chunk starts with a frame tag, a start code and the image's size. */
  private static final int IMAGE_HEADER_BYTES = 10;

  /** A chunk's content: where it starts and how long it is. */
  private record Chunk(int data, int length) {

    int end() {
      return data + length;
    }
  }

  /** The chunks of a file or of a frame that matter here; for each name, the first one. */
  private record Chunks(
      @Nullable Chunk image,
      @Nullable Chunk frame,
      @Nullable Chunk profile,
      @Nullable Chunk exif) {}

  private record Size(int width, int height) {}

  private WebpStructure() {}

  /**
   * @return the bytes to pass on to the decoder: {@code file} itself, or a copy whose header no
   *     longer announces a colour profile, when there is no usable one
   * @throws io.github.jaouadioussama.pixora.user.config.ProblemException {@code PHOTO_UNSUPPORTED}
   *     if the structure is not allowed
   */
  static byte[] check(byte[] file) {
    int end = endOfRiff(file);
    Chunks chunks = walk(file, FILE_HEADER_BYTES, end);
    int data = FILE_HEADER_BYTES + CHUNK_HEADER_BYTES;
    if (hasName(file, FILE_HEADER_BYTES, "VP8 ")) {
      // The simple format: this chunk's size is the only one there is.
      sizeOfImage(file, required(chunks.image()));
      return file;
    }
    if (!hasName(file, FILE_HEADER_BYTES, "VP8X") || uint32(file, data - 4) != VP8X_BYTES) {
      throw PhotoRefusals.unsupported();
    }
    int flags = file[data] & 0xFF;
    checkImage(file, chunks, (flags & ANIMATION_FLAG) != 0, size(file, data + 4));
    if ((flags & PROFILE_FLAG) == 0 || isUsable(file, chunks.profile())) {
      return file;
    }
    byte[] copy = file.clone();
    copy[data] = (byte) (flags & ~PROFILE_FLAG);
    return copy;
  }

  /**
   * @param checked bytes that passed {@link #check}
   * @return the content of the first {@code EXIF} chunk of the file, if it has one
   */
  static byte @Nullable [] exif(byte[] checked) {
    Chunk exif = walk(checked, FILE_HEADER_BYTES, endOfRiff(checked)).exif();
    return exif == null ? null : Arrays.copyOfRange(checked, exif.data(), exif.end());
  }

  /** Where the reader stops: at the end of the size in the RIFF header. */
  private static int endOfRiff(byte[] file) {
    if (file.length < FILE_HEADER_BYTES + CHUNK_HEADER_BYTES
        || !hasName(file, 0, "RIFF")
        || !hasName(file, 8, "WEBP")) {
      throw PhotoRefusals.unsupported();
    }
    long end = CHUNK_HEADER_BYTES + uint32(file, 4);
    if (end < FILE_HEADER_BYTES + CHUNK_HEADER_BYTES || end > file.length) {
      throw PhotoRefusals.unsupported();
    }
    return (int) end;
  }

  /**
   * Walks the chunks between {@code from} and {@code to}. Each must end there, its header included:
   * the reader follows a chunk that starts just before that end, wherever it goes.
   */
  private static Chunks walk(byte[] file, int from, int to) {
    Chunk image = null;
    Chunk frame = null;
    Chunk profile = null;
    Chunk exif = null;
    int position = from;
    while (position < to) {
      int data = position + CHUNK_HEADER_BYTES;
      if (data > to || uint32(file, position + 4) > to - data) {
        throw PhotoRefusals.unsupported();
      }
      Chunk chunk = new Chunk(data, (int) uint32(file, position + 4));
      if (hasName(file, position, "VP8L") || hasName(file, position, "ALPH")) {
        throw PhotoRefusals.unsupported();
      } else if (hasName(file, position, "VP8 ")) {
        if (image != null) {
          throw PhotoRefusals.unsupported();
        }
        image = chunk;
      } else if (frame == null && hasName(file, position, "ANMF")) {
        frame = chunk;
      } else if (profile == null && hasName(file, position, "ICCP")) {
        profile = chunk;
      } else if (exif == null && hasName(file, position, "EXIF")) {
        exif = chunk;
      }
      position = chunk.end() + (chunk.length() & 1); // Chunks are padded to an even length.
    }
    return new Chunks(image, frame, profile, exif);
  }

  /**
   * The image must be as big as the canvas or, in an animation, be the first frame's and as big as
   * that frame. Later frames are never decoded, so they are not opened.
   */
  private static void checkImage(byte[] file, Chunks top, boolean animated, Size canvas) {
    Chunk image = top.image();
    Size expected = canvas;
    if (animated) {
      Chunk frame = required(top.frame());
      if (image != null || frame.length() < FRAME_HEADER_BYTES) {
        throw PhotoRefusals.unsupported();
      }
      image = walk(file, frame.data() + FRAME_HEADER_BYTES, frame.end()).image();
      expected = size(file, frame.data() + 6);
    }
    if (!sizeOfImage(file, required(image)).equals(expected)) {
      throw PhotoRefusals.unsupported();
    }
  }

  private static Chunk required(@Nullable Chunk chunk) {
    if (chunk == null) {
      throw PhotoRefusals.unsupported();
    }
    return chunk;
  }

  /** Only a key frame, the lowest bit of its tag at 0, states its size. */
  private static Size sizeOfImage(byte[] file, Chunk image) {
    if (image.length() < IMAGE_HEADER_BYTES || (file[image.data()] & 1) != 0) {
      throw PhotoRefusals.unsupported();
    }
    // 14 bits each; the two above them ask for scaling.
    return new Size(
        uint16(file, image.data() + 6) & 0x3FFF, uint16(file, image.data() + 8) & 0x3FFF);
  }

  /** A canvas or frame size: two numbers of 24 bits, each one less than the side. */
  private static Size size(byte[] file, int position) {
    return new Size(1 + uint24(file, position), 1 + uint24(file, position + 3));
  }

  private static boolean isUsable(byte[] file, @Nullable Chunk profile) {
    return profile != null
        && ColourProfile.isUsable(Arrays.copyOfRange(file, profile.data(), profile.end()));
  }

  private static boolean hasName(byte[] file, int position, String name) {
    byte[] expected = name.getBytes(StandardCharsets.US_ASCII);
    return Arrays.equals(file, position, position + expected.length, expected, 0, expected.length);
  }

  private static int uint16(byte[] file, int position) {
    return (file[position] & 0xFF) | (file[position + 1] & 0xFF) << 8;
  }

  private static int uint24(byte[] file, int position) {
    return uint16(file, position) | (file[position + 2] & 0xFF) << 16;
  }

  private static long uint32(byte[] file, int position) {
    return Integer.toUnsignedLong(
        ByteBuffer.wrap(file, position, 4).order(ByteOrder.LITTLE_ENDIAN).getInt());
  }
}
