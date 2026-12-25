package io.github.jaouadioussama.pixora.user.photo;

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

  /**
   * @param profile the profile to read the colours with, when the reader has not applied it
   */
  static BufferedImage onWhite(BufferedImage decoded, @Nullable ICC_Profile profile) {
    BufferedImage image =
        decoded.getColorModel() instanceof IndexColorModel palette
            ? palette.convertToIntDiscrete(decoded.getRaster(), false)
            : decoded;
    int width = image.getWidth();
    int height = image.getHeight();
    ColorModel model = image.getColorModel();
    int bands = model.getNumColorComponents();
    WritableRaster colours =
        Raster.createInterleavedRaster(DataBuffer.TYPE_BYTE, width, height, bands, null);
    int[] alpha = new int[width * height];
    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        for (int band = 0; band < bands; band++) {
          colours.setSample(x, y, band, eightBit(image, x, y, band));
        }
        alpha[y * width + x] = model.hasAlpha() ? eightBit(image, x, y, bands) : OPAQUE;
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
}
