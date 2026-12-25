package io.github.jaouadioussama.pixora.user.photo;

import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;

/**
 * Turns a checked photo into its two profile JPEGs (ADR-0030, section 4, steps 7 to 9): the framed
 * square, upright, in sRGB on white, with no metadata.
 */
final class PhotoRenderer {

  private static final int LARGE = 400;
  private static final int SMALL = 128;
  private static final float QUALITY = 0.85f;

  /** A larger square is subsampled, and stays at least this wide for the bicubic scaling. */
  private static final int SAMPLED_SIDE = 800;

  /** The 400 × 400 and the 128 × 128 file of a profile photo. */
  @SuppressWarnings("ArrayRecordComponent") // never compared
  record ProfileJpegs(byte[] large, byte[] small) {}

  private PhotoRenderer() {}

  /**
   * @throws io.github.jaouadioussama.pixora.user.config.ProblemException {@code PHOTO_UNSUPPORTED}
   *     if the photo can't be decoded or converted
   */
  static ProfileJpegs render(CheckedPhoto photo) {
    BufferedImage square;
    try {
      BufferedImage stored = SrgbPixels.onWhite(decodeCrop(photo), PngProfile.of(photo));
      square = upright(stored, photo.orientation());
    } catch (IOException | RuntimeException e) {
      // A damaged file or profile can make a reader or the colour conversion throw almost anything.
      throw PhotoRefusals.unsupported();
    }
    return new ProfileJpegs(jpeg(scale(square, LARGE)), jpeg(scale(square, SMALL)));
  }

  /**
   * @return the square, from the first frame of an animated file
   * @throws io.github.jaouadioussama.pixora.user.config.ProblemException {@code PHOTO_UNSUPPORTED}
   *     if the file is cut off or corrupt
   */
  private static BufferedImage decodeCrop(CheckedPhoto photo) throws IOException {
    ImageReader reader = photo.format().reader(photo.bytes());
    try {
      AtomicBoolean damaged = new AtomicBoolean();
      reader.addIIOReadWarningListener(
          (source, warning) -> {
            if (meansDamage(warning)) {
              damaged.set(true);
            }
          });
      Rectangle region = photo.storedCrop();
      int step = Math.max(1, region.width / SAMPLED_SIDE);
      ImageReadParam param = reader.getDefaultReadParam();
      param.setSourceRegion(region);
      param.setSourceSubsampling(step, step, 0, 0);
      BufferedImage square = reader.read(0, param);
      if (damaged.get()) {
        throw PhotoRefusals.unsupported();
      }
      return square;
    } finally {
      reader.dispose();
    }
  }

  /**
   * The native JPEG decoder only warns when data is missing or wrong, and makes up the pixels. Its
   * other warnings are common on good photos.
   */
  private static boolean meansDamage(String warning) {
    String text = warning.toLowerCase(Locale.ROOT);
    return text.contains("premature end") || text.contains("bad huffman code");
  }

  /** Applies the EXIF orientation to a square, pixel for pixel. */
  private static BufferedImage upright(BufferedImage stored, int orientation) {
    int side = stored.getWidth();
    BufferedImage upright = new BufferedImage(side, side, BufferedImage.TYPE_INT_RGB);
    for (int v = 0; v < side; v++) {
      for (int u = 0; u < side; u++) {
        int x =
            switch (orientation) {
              case 2, 3 -> side - 1 - u;
              case 5, 6 -> v;
              case 7, 8 -> side - 1 - v;
              default -> u;
            };
        int y =
            switch (orientation) {
              case 3, 4 -> side - 1 - v;
              case 5, 8 -> u;
              case 6, 7 -> side - 1 - u;
              default -> v;
            };
        upright.setRGB(u, v, stored.getRGB(x, y));
      }
    }
    return upright;
  }

  /**
   * Scales with bicubic interpolation. It only looks at a few pixels around each point, so a large
   * square is halved first: in one step, a fine pattern would alias.
   */
  private static BufferedImage scale(BufferedImage square, int side) {
    BufferedImage image = square;
    while (image.getWidth() >= 2 * side) {
      image = draw(image, image.getWidth() / 2);
    }
    return draw(image, side);
  }

  private static BufferedImage draw(BufferedImage image, int side) {
    BufferedImage scaled = new BufferedImage(side, side, BufferedImage.TYPE_INT_RGB);
    Graphics2D graphics = scaled.createGraphics();
    graphics.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
    graphics.drawImage(image, 0, 0, side, side, null);
    graphics.dispose();
    return scaled;
  }

  /** A JPEG with a JFIF header and nothing else: no EXIF, XMP or colour profile. */
  private static byte[] jpeg(BufferedImage image) {
    ImageWriter writer = jdkWriter();
    ByteArrayOutputStream file = new ByteArrayOutputStream();
    try (var output = new MemoryCacheImageOutputStream(file)) {
      writer.setOutput(output);
      ImageWriteParam param = writer.getDefaultWriteParam();
      param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
      param.setCompressionQuality(QUALITY);
      writer.write(null, new IIOImage(image, null, null), param);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } finally {
      writer.dispose();
    }
    return file.toByteArray();
  }

  /** TwelveMonkeys registers a JPEG writer ahead of the JDK's. */
  private static ImageWriter jdkWriter() {
    var writers = ImageIO.getImageWritersByFormatName("jpeg");
    ImageWriter writer = writers.next();
    while (!writer.getClass().getName().startsWith("com.sun.")) {
      writer = writers.next();
    }
    return writer;
  }
}
