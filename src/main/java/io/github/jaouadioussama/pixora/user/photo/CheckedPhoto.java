package io.github.jaouadioussama.pixora.user.photo;

import java.io.IOException;
import javax.imageio.ImageReader;

/**
 * A photo that may be decoded (ADR-0030, section 4, steps 4 to 6, and ADR-0032).
 *
 * @param bytes the checked bytes: the only ones to give a reader
 * @param width the width as stored, before the orientation is applied
 * @param height the height as stored
 * @param orientation the EXIF orientation, 1 to 8
 */
@SuppressWarnings("ArrayRecordComponent") // never compared
record CheckedPhoto(byte[] bytes, PhotoFormat format, int width, int height, int orientation) {

  private static final long MAX_PIXELS = 50_000_000;

  /** The most a JPEG can have. The PNG reader allocates whole rows, whatever is asked for. */
  private static final int MAX_SIDE = 65_535;

  /** Orientations from this one on turn the photo a quarter, so its sides swap. */
  private static final int FIRST_QUARTER_TURN = 5;

  private record Size(int width, int height) {}

  /**
   * Checks the file without decoding it.
   *
   * @param crop the square to keep, in pixels of the upright photo
   * @throws io.github.jaouadioussama.pixora.user.config.ProblemException {@code PHOTO_UNSUPPORTED}
   *     if the file can't be used as a photo, {@code PHOTO_CROP_INVALID} if the square doesn't fit
   */
  static CheckedPhoto check(byte[] file, Crop crop) {
    PhotoFormat format = PhotoFormat.of(file);
    byte[] bytes = format.checkStructure(file);
    Size size = sizeInHeader(format, bytes);
    int orientation = ExifOrientation.of(format, bytes);
    boolean turned = orientation >= FIRST_QUARTER_TURN;
    if (!crop.fits(turned ? size.height() : size.width(), turned ? size.width() : size.height())) {
      throw PhotoRefusals.cropInvalid();
    }
    return new CheckedPhoto(bytes, format, size.width(), size.height(), orientation);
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
