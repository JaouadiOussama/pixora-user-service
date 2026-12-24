package io.github.jaouadioussama.pixora.user.photo;

import java.io.IOException;
import javax.imageio.ImageReader;

/**
 * A photo that may be decoded (ADR-0030, section 4, steps 4 and 5, and ADR-0032).
 *
 * @param bytes the checked bytes: the only ones to give a reader
 * @param width the width as stored, before any EXIF orientation
 * @param height the height as stored
 */
@SuppressWarnings("ArrayRecordComponent") // never compared
record CheckedPhoto(byte[] bytes, PhotoFormat format, int width, int height) {

  private static final long MAX_PIXELS = 50_000_000;

  /** The most a JPEG can have. The PNG reader allocates whole rows, whatever is asked for. */
  private static final int MAX_SIDE = 65_535;

  private record Size(int width, int height) {}

  /**
   * Checks the file without decoding it.
   *
   * @throws io.github.jaouadioussama.pixora.user.config.ProblemException {@code PHOTO_UNSUPPORTED}
   *     if the file can't be used as a photo
   */
  static CheckedPhoto check(byte[] file) {
    PhotoFormat format = PhotoFormat.of(file);
    byte[] bytes = format.checkStructure(file);
    Size size = sizeInHeader(format, bytes);
    return new CheckedPhoto(bytes, format, size.width(), size.height());
  }

  private static Size sizeInHeader(PhotoFormat format, byte[] bytes) {
    ImageReader reader = format.reader(bytes);
    Size size;
    try {
      size = new Size(reader.getWidth(0), reader.getHeight(0));
    } catch (IOException | RuntimeException e) {
      // A damaged file or profile can make a reader throw almost anything.
      throw PhotoRefusals.unsupported();
    } finally {
      reader.dispose();
    }
    if (size.width() < 1
        || size.height() < 1
        || size.width() > MAX_SIDE
        || size.height() > MAX_SIDE
        || (long) size.width() * size.height() > MAX_PIXELS) {
      throw PhotoRefusals.unsupported();
    }
    return size;
  }
}
