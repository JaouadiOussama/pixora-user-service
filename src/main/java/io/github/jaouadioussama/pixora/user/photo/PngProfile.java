package io.github.jaouadioussama.pixora.user.photo;

import com.drew.imaging.png.PngChunk;
import com.drew.imaging.png.PngChunkReader;
import com.drew.imaging.png.PngChunkType;
import com.drew.imaging.png.PngProcessingException;
import com.drew.lang.SequentialByteArrayReader;
import java.awt.color.ICC_Profile;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Set;
import java.util.zip.InflaterInputStream;
import org.jspecify.annotations.Nullable;

/**
 * A PNG's colour profile, which the JDK's reader never applies (ADR-0032, section 2). The readers
 * of the other formats apply theirs, and the structure check has dropped an unusable one.
 */
final class PngProfile {

  private PngProfile() {}

  /**
   * @return the profile to convert with, or {@code null} if the photo is not a PNG or has none that
   *     can be used
   */
  static @Nullable ICC_Profile of(CheckedPhoto photo) {
    if (photo.format() != PhotoFormat.PNG) {
      return null;
    }
    try {
      Iterator<PngChunk> chunks =
          new PngChunkReader()
              .extract(new SequentialByteArrayReader(photo.bytes()), Set.of(PngChunkType.iCCP))
              .iterator();
      return chunks.hasNext() ? inflate(chunks.next().getBytes()) : null;
    } catch (PngProcessingException | IOException e) {
      return null;
    }
  }

  /** The chunk holds a name, a zero byte, the compression method and the compressed profile. */
  private static @Nullable ICC_Profile inflate(byte[] chunk) throws IOException {
    int start = new String(chunk, StandardCharsets.ISO_8859_1).indexOf('\0') + 2;
    if (start < 2 || start >= chunk.length) {
      return null;
    }
    var compressed = new ByteArrayInputStream(chunk, start, chunk.length - start);
    try (var inflated = new InflaterInputStream(compressed)) {
      // One byte more than we accept, to tell that there is more without reading it all.
      byte[] data = inflated.readNBytes(ColourProfile.MAX_BYTES + 1);
      return data.length > ColourProfile.MAX_BYTES ? null : ColourProfile.usable(data);
    }
  }
}
