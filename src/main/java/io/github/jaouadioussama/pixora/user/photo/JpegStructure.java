package io.github.jaouadioussama.pixora.user.photo;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Checks a JPEG's segments on its bytes, before any Image I/O reader gets them (ADR-0032, section
 * 1, as amended by ADR-0036). What passes is baseline, extended or progressive, holds only the
 * usual segments, has at most 100 {@code DHT} and 100 {@code DQT} segments before its first scan,
 * and at most 100 scans and 1,000 {@code APP1} and {@code APP2} segments up to the end of the
 * image. Bytes after that end, such as the video of a motion photo, are not looked at.
 */
final class JpegStructure {

  private static final int MAX_SCANS = 100;

  /**
   * The most {@code DHT}, and the most {@code DQT}, before the first scan. A reader allocates full
   * tables for each of these segments, even an empty one.
   */
  private static final int MAX_TABLE_SEGMENTS = 100;

  /**
   * The most {@code APP1} and {@code APP2} segments, both kinds together. The native decoder walks
   * the list of those it has kept to add each new one.
   */
  private static final int MAX_APP1_AND_APP2_SEGMENTS = 1_000;

  private static final int DHT = 0xC4;
  private static final int DQT = 0xDB;
  private static final int SOI = 0xD8;
  private static final int EOI = 0xD9;
  private static final int SOS = 0xDA;
  private static final int APP1 = 0xE1;
  private static final int APP2 = 0xE2;

  private static final byte[] PROFILE_NAME = "ICC_PROFILE".getBytes(StandardCharsets.US_ASCII);

  /** After the name come a zero byte, the chunk's number and the number of chunks. */
  private static final int CHUNK_HEADER_BYTES = PROFILE_NAME.length + 3;

  /** A profile segment: from its {@code FF} to the byte after it, and whether a scan came first. */
  private record Segment(int start, int end, boolean afterScan) {

    int payload() {
      return start + 4;
    }
  }

  private JpegStructure() {}

  /**
   * @return the bytes to pass on to the decoder: {@code file} itself, or a copy without its colour
   *     profile when that profile is unusable
   * @throws ProblemException {@code PHOTO_UNSUPPORTED} if the structure is not allowed
   */
  static byte[] check(byte[] file) {
    List<Segment> profile = walk(file);
    return profile.isEmpty() || isUsable(file, profile) ? file : without(file, profile);
  }

  /** Walks the segments and returns those of the colour profile. */
  private static List<Segment> walk(byte[] file) {
    if (file.length < 2 || byteAt(file, 0) != 0xFF || byteAt(file, 1) != SOI) {
      throw PhotoRefusals.unsupported();
    }
    List<Segment> profile = new ArrayList<>();
    boolean frameSeen = false;
    int scans = 0;
    int huffmanTables = 0;
    int quantizationTables = 0;
    int app1AndApp2 = 0;
    int position = 2;
    // Each turn starts where a marker must be.
    while (position < file.length) {
      if (byteAt(file, position) != 0xFF) {
        throw PhotoRefusals.unsupported();
      }
      while (position < file.length && byteAt(file, position) == 0xFF) {
        position++;
      }
      if (position == file.length) {
        break;
      }
      int start = position - 1;
      int marker = byteAt(file, position++);
      if (marker == EOI) {
        break;
      }
      if (isFrameHeader(marker) && !frameSeen) {
        frameSeen = true;
      } else if (marker == SOS && frameSeen && scans < MAX_SCANS) {
        scans++;
      } else if (!isTableOrMetadata(marker)) {
        throw PhotoRefusals.unsupported();
      }
      if (scans == 0
          && (marker == DHT && ++huffmanTables > MAX_TABLE_SEGMENTS
              || marker == DQT && ++quantizationTables > MAX_TABLE_SEGMENTS)) {
        throw PhotoRefusals.unsupported();
      }
      if ((marker == APP1 || marker == APP2) && ++app1AndApp2 > MAX_APP1_AND_APP2_SEGMENTS) {
        throw PhotoRefusals.unsupported();
      }
      int end = endOfSegment(file, position);
      if (marker == APP2 && startsWithProfileName(file, position + 2, end)) {
        profile.add(new Segment(start, end, scans > 0));
      }
      position = marker == SOS ? endOfCompressedData(file, end) : end;
    }
    if (scans == 0) {
      throw PhotoRefusals.unsupported();
    }
    return profile;
  }

  /** {@code SOF0}, {@code SOF1} and {@code SOF2}. */
  private static boolean isFrameHeader(int marker) {
    return marker >= 0xC0 && marker <= 0xC2;
  }

  /** {@code APP0} to {@code APP15}, {@code COM}, {@code DQT}, {@code DHT} and {@code DRI}. */
  private static boolean isTableOrMetadata(int marker) {
    return (marker >= 0xE0 && marker <= 0xEF)
        || marker == 0xFE
        || marker == DQT
        || marker == DHT
        || marker == 0xDD;
  }

  /** The position after a segment whose two length bytes are at {@code position}. */
  private static int endOfSegment(byte[] file, int position) {
    if (file.length - position < 2) {
      throw PhotoRefusals.unsupported();
    }
    int length = byteAt(file, position) << 8 | byteAt(file, position + 1);
    if (length < 2 || length > file.length - position) {
      throw PhotoRefusals.unsupported();
    }
    return position + length;
  }

  /**
   * The position of the {@code FF} of the next marker after the data of a scan, or the end of the
   * file. A stuffed {@code FF 00}, a restart marker and a fill byte are part of the data.
   */
  private static int endOfCompressedData(byte[] file, int from) {
    for (int i = from; i < file.length - 1; i++) {
      if (byteAt(file, i) == 0xFF) {
        int next = byteAt(file, i + 1);
        if (next != 0x00 && next != 0xFF && (next < 0xD0 || next > 0xD7)) {
          return i;
        }
      }
    }
    return file.length;
  }

  private static boolean startsWithProfileName(byte[] file, int from, int to) {
    return to - from >= PROFILE_NAME.length
        && Arrays.equals(
            file, from, from + PROFILE_NAME.length, PROFILE_NAME, 0, PROFILE_NAME.length);
  }

  /**
   * Whether the segments hold chunks 1 to n of one usable profile, each once. A decoder reads the
   * segments before the first scan only, so one after it would make us judge a profile the decoder
   * never sees.
   */
  private static boolean isUsable(byte[] file, List<Segment> profile) {
    byte[][] chunks = new byte[profile.size()][];
    for (Segment segment : profile) {
      int data = segment.payload() + CHUNK_HEADER_BYTES;
      if (segment.afterScan()
          || data > segment.end()
          || byteAt(file, data - 3) != 0
          || byteAt(file, data - 1) != chunks.length) {
        return false;
      }
      int number = byteAt(file, data - 2);
      if (number < 1 || number > chunks.length || chunks[number - 1] != null) {
        return false;
      }
      chunks[number - 1] = Arrays.copyOfRange(file, data, segment.end());
    }
    ByteArrayOutputStream joined = new ByteArrayOutputStream();
    for (byte[] chunk : chunks) {
      joined.writeBytes(chunk);
    }
    return ColourProfile.isUsable(joined.toByteArray());
  }

  private static byte[] without(byte[] file, List<Segment> segments) {
    ByteArrayOutputStream kept = new ByteArrayOutputStream(file.length);
    int from = 0;
    for (Segment segment : segments) {
      kept.write(file, from, segment.start() - from);
      from = segment.end();
    }
    kept.write(file, from, file.length - from);
    return kept.toByteArray();
  }

  private static int byteAt(byte[] file, int position) {
    return file[position] & 0xFF;
  }
}
