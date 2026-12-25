package io.github.jaouadioussama.pixora.user.photo;

import com.drew.imaging.png.PngChunk;
import com.drew.imaging.png.PngChunkReader;
import com.drew.imaging.png.PngChunkType;
import com.drew.imaging.png.PngProcessingException;
import com.drew.lang.SequentialByteArrayReader;
import java.awt.color.ColorSpace;
import java.awt.color.ICC_ColorSpace;
import java.awt.color.ICC_Profile;
import java.awt.image.BufferedImage;
import java.awt.image.ColorConvertOp;
import java.awt.image.ColorModel;
import java.awt.image.DataBuffer;
import java.awt.image.IndexColorModel;
import java.awt.image.Raster;
import java.awt.image.WritableRaster;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.zip.InflaterInputStream;
import org.jspecify.annotations.Nullable;

/**
 * A decoded photo as sRGB pixels, with its transparency on white (ADR-0030, section 4, step 8).
 *
 * <p>It works on the samples rather than drawing the image, because Java takes grey without a
 * profile as linear light and would make it lighter.
 */
final class SrgbPixels {

  private static final int OPAQUE = 255;

  private SrgbPixels() {}

  static BufferedImage onWhite(BufferedImage decoded, CheckedPhoto photo) {
    ICC_Profile profile = pngProfile(photo);
    BufferedImage image =
        decoded.getColorModel() instanceof IndexColorModel palette
            ? palette.convertToIntDiscrete(decoded.getRaster(), false)
            : decoded;
    int width = image.getWidth();
    int height = image.getHeight();
    ColorModel model = image.getColorModel();
    int colourBands = model.getNumColorComponents();
    // Java reads grey of under 8 bits as a palette, which gives three equal bands: a grey profile
    // takes one of them.
    boolean greyAsPalette =
        profile != null && profile.getNumComponents() == 1 && isGrey(decoded.getColorModel());
    int bands = greyAsPalette ? 1 : colourBands;
    WritableRaster colours =
        Raster.createInterleavedRaster(DataBuffer.TYPE_BYTE, width, height, bands, null);
    int[] alpha = new int[width * height];
    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        for (int band = 0; band < bands; band++) {
          colours.setSample(x, y, band, eightBit(image, x, y, band));
        }
        alpha[y * width + x] = model.hasAlpha() ? eightBit(image, x, y, colourBands) : OPAQUE;
      }
    }
    Raster srgb = toSrgb(colours, model.getColorSpace(), profile);
    BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        int a = alpha[y * width + x];
        int rgb = 0;
        for (int band = 0; band < 3; band++) {
          // A grey photo without a profile has one band, which gives all three.
          int value = srgb.getSample(x, y, Math.min(band, srgb.getNumBands() - 1));
          rgb = rgb << 8 | (value * a + OPAQUE * (OPAQUE - a) + OPAQUE / 2) / OPAQUE;
        }
        result.setRGB(x, y, rgb);
      }
    }
    return result;
  }

  private static boolean isGrey(ColorModel model) {
    return model instanceof IndexColorModel palette
        && IntStream.range(0, palette.getMapSize())
            .map(palette::getRGB)
            .allMatch(rgb -> (rgb >> 8 & 0xFFFF) == (rgb & 0xFFFF)); // red = green = blue
  }

  private static int eightBit(BufferedImage image, int x, int y, int band) {
    int max = (1 << image.getColorModel().getComponentSize(band)) - 1;
    return (image.getRaster().getSample(x, y, band) * OPAQUE + max / 2) / max;
  }

  private static Raster toSrgb(
      WritableRaster colours, ColorSpace space, @Nullable ICC_Profile profile) {
    ColorSpace srgb = ColorSpace.getInstance(ColorSpace.CS_sRGB);
    if (profile == null
        && (space.isCS_sRGB() || space == ColorSpace.getInstance(ColorSpace.CS_GRAY))) {
      return colours;
    }
    ColorSpace from = profile == null ? space : new ICC_ColorSpace(profile);
    WritableRaster converted =
        Raster.createInterleavedRaster(
            DataBuffer.TYPE_BYTE, colours.getWidth(), colours.getHeight(), 3, null);
    return new ColorConvertOp(from, srgb, null).filter(colours, converted);
  }

  /** The JDK's reader never applies a PNG's profile; the other readers apply theirs. */
  private static @Nullable ICC_Profile pngProfile(CheckedPhoto photo) {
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

  /** From an {@code iCCP} chunk: a name, a zero byte, a method, then the profile, deflated. */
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
