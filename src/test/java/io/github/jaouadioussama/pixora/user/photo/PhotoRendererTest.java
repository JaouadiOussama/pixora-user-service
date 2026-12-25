package io.github.jaouadioussama.pixora.user.photo;

import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.bytes;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.concat;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.insertAfterStart;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.segment;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.srgbProfile;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.withDeclaredSize;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import io.github.jaouadioussama.pixora.user.photo.PhotoRenderer.ProfileJpegs;
import java.awt.Color;
import java.awt.color.ColorSpace;
import java.awt.color.ICC_Profile;
import java.awt.image.BufferedImage;
import java.awt.image.ComponentColorModel;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferByte;
import java.awt.image.IndexColorModel;
import java.awt.image.Raster;
import java.awt.image.WritableRaster;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.function.IntBinaryOperator;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.zip.DeflaterOutputStream;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Surefire runs the tests with {@code -Xmx512m}, the heap of the service. */
class PhotoRendererTest {

  private static final int RED = 0xFF0000;
  private static final int GREEN = 0x00FF00;
  private static final int BLUE = 0x0000FF;
  private static final int WHITE = 0xFFFFFF;

  /** 50 megapixels, the most we accept, is just over this side squared. */
  private static final int LARGEST_SIDE = 7_071;

  @Test
  void shouldKeepExactlyTheRequestedSquare() {
    byte[] file = png(image(300, 200, (x, y) -> quadrants(x - 100, y - 40, 80)));

    ProfileJpegs jpegs = render(file, new Crop(100, 40, 80));

    assertQuadrants(jpegs.large(), 400, 4);
    assertQuadrants(jpegs.small(), 128, 4);
  }

  @ParameterizedTest
  @ValueSource(ints = {1, 2, 3, 4, 5, 6, 7, 8})
  void shouldTurnThePhotoUprightAndDropItsMetadata(int orientation) {
    // Upright it is 64 x 96, with the square away from every edge and from the middle.
    BufferedImage upright = image(64, 96, (x, y) -> quadrants(x - 4, y - 40, 48));
    byte[] exif =
        ExifBytes.tiff(
            ExifBytes.entry(0x010F, 2, 4, 0x43616D00), // Make
            ExifBytes.entry(ExifBytes.ORIENTATION, ExifBytes.SHORT, 1, orientation << 16),
            ExifBytes.entry(0x8825, 4, 1, 8)); // GPS
    byte[] file =
        insertAfterStart(
            jpeg(stored(upright, orientation)),
            ExifBytes.app1(exif),
            segment(0xE1, "http://ns.adobe.com/xap/1.0/\0<x/>".getBytes(StandardCharsets.US_ASCII)),
            JpegBytes.iccSegment(1, 1, srgbProfile()));

    ProfileJpegs jpegs = render(file, new Crop(4, 40, 48));

    // Away from the edges, where the JPEG we start from mixes the colour with the black around.
    assertQuadrants(jpegs.large(), 400, 16);
    // JFIF, tables, frame and scan: nothing that could carry metadata.
    assertThat(markers(jpegs.large())).containsOnly(0xE0, 0xDB, 0xC0, 0xC4, 0xDA);
    assertThat(markers(jpegs.small())).containsOnly(0xE0, 0xDB, 0xC0, 0xC4, 0xDA);
    // Quality 85: the first value of the standard luminance table, 16, becomes 5.
    assertThat(jpegs.large()[indexOf(jpegs.large(), bytes(0xFF, 0xDB)) + 5]).isEqualTo((byte) 5);
  }

  static Stream<Arguments> photos() throws IOException {
    byte[] printProfile = withDeclaredSize(Arrays.copyOf(srgbProfile(), 1_100_000), 1_100_000);
    byte[] printCmyk =
        insertAfterStart(cmykJpeg(64, false), JpegBytes.iccSegments(printProfile, 20));
    byte[] large =
        Files.readAllBytes(Path.of("src/test/resources/photos/lossy-23-megapixels.webp"));
    return Stream.of(
        Arguments.of(Named.of("WebP", WebpBytes.webp(WebpBytes.image())), 16),
        Arguments.of(Named.of("WebP over 22 megapixels", large), 4_600),
        // Red: no cyan, all magenta and yellow. Adobe stores CMYK inverted.
        Arguments.of(Named.of("CMYK JPEG", cmykJpeg(64, false)), 64),
        Arguments.of(Named.of("CMYK JPEG with a print profile over 1 MB", printCmyk), 64),
        // The largest files, in the service's heap.
        Arguments.of(
            Named.of("50 MP progressive CMYK JPEG", cmykJpeg(LARGEST_SIDE, true)), LARGEST_SIDE),
        Arguments.of(Named.of("50 MP lossy WebP", greyWebp(LARGEST_SIDE)), LARGEST_SIDE));
  }

  @ParameterizedTest
  @MethodSource("photos")
  void shouldMakeBothSizes(byte[] file, int side) {
    ProfileJpegs jpegs = render(file, new Crop(0, 0, side));

    assertThat(decode(jpegs.large()).getWidth()).isEqualTo(400);
    assertThat(decode(jpegs.large()).getHeight()).isEqualTo(400);
    assertThat(decode(jpegs.small()).getWidth()).isEqualTo(128);
    assertThat(decode(jpegs.small()).getHeight()).isEqualTo(128);
  }

  static Stream<Arguments> transparentPngs() {
    IndexColorModel palette =
        new IndexColorModel(8, 2, new byte[2], new byte[2], new byte[2], 0); // entry 0 is clear
    BufferedImage half = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
    half.setRGB(0, 0, 8, 8, IntStream.range(0, 64).map(i -> 0x80000000).toArray(), 0, 8);
    return Stream.of(
        Arguments.of(Named.of("clear", png(new BufferedImage(8, 8, half.getType()))), WHITE),
        Arguments.of(Named.of("half clear black", png(half)), 0x7F7F7F),
        Arguments.of(
            Named.of(
                "palette", png(new BufferedImage(8, 8, BufferedImage.TYPE_BYTE_INDEXED, palette))),
            WHITE),
        Arguments.of(Named.of("clear grey", greyAlphaPng(0, 0)), WHITE));
  }

  @ParameterizedTest
  @MethodSource("transparentPngs")
  void shouldPutTransparencyOnWhite(byte[] file, int expected) {
    assertColour(render(file, new Crop(0, 0, 8)).large(), 200, 200, expected);
  }

  static Stream<Named<byte[]>> greys() {
    BufferedImage eightBit = new BufferedImage(8, 8, BufferedImage.TYPE_BYTE_GRAY);
    BufferedImage sixteenBit = new BufferedImage(8, 8, BufferedImage.TYPE_USHORT_GRAY);
    for (int i = 0; i < 64; i++) {
      eightBit.getRaster().setSample(i % 8, i / 8, 0, 128);
      sixteenBit.getRaster().setSample(i % 8, i / 8, 0, 0x8000); // half, low byte 0
    }
    return Stream.of(
        Named.of("grey JPEG", jpeg(eightBit)),
        Named.of("grey PNG", png(eightBit)),
        Named.of("16-bit grey PNG", png(sixteenBit)),
        Named.of("grey PNG with alpha", greyAlphaPng(128, 255)));
  }

  @ParameterizedTest
  @MethodSource("greys")
  void shouldKeepTheLevelOfAGreyPhoto(byte[] file) {
    // Java takes grey without a profile as linear light, which would give 188.
    assertColour(render(file, new Crop(0, 0, 8)).large(), 200, 200, 0x808080);
  }

  static Stream<Arguments> pngProfiles() {
    // In linear light, 128 is sRGB 188.
    byte[] linear = ICC_Profile.getInstance(ColorSpace.CS_LINEAR_RGB).getData();
    byte[] overstated = withDeclaredSize(linear, linear.length + 1);
    return Stream.of(
        Arguments.of(Named.of("usable", iccp(linear, 0)), 0xBCBCBC),
        Arguments.of(Named.of("declaring too much", iccp(overstated, 0)), 0x808080),
        // Read whole, this would exhaust the heap.
        Arguments.of(Named.of("inflating past the heap", iccp(linear, 600)), 0x808080));
  }

  @ParameterizedTest
  @MethodSource("pngProfiles")
  void shouldApplyAPngProfileOnlyWhenItIsUsable(byte[] chunk, int expected) {
    byte[] file = withChunk(png(image(8, 8, (x, y) -> 0x808080)), chunk);

    assertColour(render(file, new Crop(0, 0, 8)).large(), 200, 200, expected);
  }

  @Test
  void shouldScaleASmallSquareUp() {
    ProfileJpegs jpegs = render(png(image(9, 9, (x, y) -> BLUE)), new Crop(4, 4, 1));

    assertColour(jpegs.large(), 0, 0, BLUE);
    assertColour(jpegs.large(), 399, 399, BLUE);
  }

  @Test
  void shouldAverageAFinePatternWhenScalingDown() {
    byte[] file = png(image(1_100, 1_100, (x, y) -> x % 2 == 0 ? 0 : WHITE));

    BufferedImage small = decode(render(file, new Crop(0, 0, 1_100)).small());

    for (int x = 2; x < 126; x++) {
      assertThat(new Color(small.getRGB(x, 64)).getRed()).isBetween(112, 144);
    }
  }

  static Stream<Named<byte[]>> damaged() {
    Random random = new Random(1);
    BufferedImage noise = image(64, 64, (x, y) -> random.nextInt(0x1000000));
    byte[] jpeg = jpeg(noise);
    int data = indexOf(jpeg, bytes(0xFF, 0xDA)) + 14;
    byte[] png = png(noise);
    byte[] allOnes = JpegBytes.repeat(bytes(0xFF, 0x00), 2_000);
    return Stream.of(
        Named.of("a cut-off JPEG", Arrays.copyOf(jpeg, (data + jpeg.length) / 2)),
        Named.of("a corrupt JPEG", concat(Arrays.copyOf(jpeg, data), allOnes, JpegBytes.EOI)),
        Named.of("a cut-off PNG", Arrays.copyOf(png, png.length / 2)),
        // The header is right, the data stops after it.
        Named.of("a cut-off WebP", WebpBytes.webp(WebpBytes.image(16, 16))),
        Named.of("a JPEG with an empty DQT", insertAfterStart(jpeg, segment(0xDB, bytes()))),
        Named.of("a huge image in a tiny file", WebpBytes.webp(WebpBytes.image(5_000, 5_000))),
        // Java loads a profile without tags, but can't convert with it.
        Named.of("a PNG profile that can't convert", withChunk(png, iccp(withoutTags(), 0))));
  }

  @ParameterizedTest
  @MethodSource("damaged")
  void shouldRefuseADamagedFileAsUnsupported(byte[] file) {
    assertThatThrownBy(() -> render(file, new Crop(0, 0, 16)))
        .isInstanceOfSatisfying(
            ProblemException.class,
            problem -> assertThat(problem.code()).isEqualTo("PHOTO_UNSUPPORTED"));
  }

  private static ProfileJpegs render(byte[] file, Crop crop) {
    return PhotoRenderer.render(CheckedPhoto.check(file, crop));
  }

  private static int quadrants(int x, int y, int side) {
    if (x < 0 || y < 0 || x >= side || y >= side) {
      return 0;
    }
    int left = y < side / 2 ? RED : BLUE;
    int right = y < side / 2 ? GREEN : WHITE;
    return x < side / 2 ? left : right;
  }

  /** Red, green, blue and white quarters that reach the edges, so that no black border shows. */
  private static void assertQuadrants(byte[] jpeg, int side, int near) {
    int far = side - 1 - near;
    assertThat(decode(jpeg).getWidth()).isEqualTo(side);
    assertColour(jpeg, near, near, RED);
    assertColour(jpeg, far, near, GREEN);
    assertColour(jpeg, near, far, BLUE);
    assertColour(jpeg, far, far, WHITE);
  }

  private static void assertColour(byte[] jpeg, int x, int y, int expected) {
    int actual = decode(jpeg).getRGB(x, y);
    for (int shift = 0; shift <= 16; shift += 8) {
      assertThat(actual >> shift & 0xFF).isCloseTo(expected >> shift & 0xFF, within(6));
    }
  }

  private static BufferedImage image(int width, int height, IntBinaryOperator colour) {
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        image.setRGB(x, y, colour.applyAsInt(x, y));
      }
    }
    return image;
  }

  /** The pixels a camera would store for this upright photo and EXIF orientation. */
  private static BufferedImage stored(BufferedImage upright, int orientation) {
    boolean turned = orientation >= 5;
    int width = turned ? upright.getHeight() : upright.getWidth();
    int height = turned ? upright.getWidth() : upright.getHeight();
    return image(
        width,
        height,
        (x, y) -> {
          int right = width - 1 - x;
          int up = height - 1 - y;
          return switch (orientation) {
            case 2 -> upright.getRGB(right, y);
            case 3 -> upright.getRGB(right, up);
            case 4 -> upright.getRGB(x, up);
            case 5 -> upright.getRGB(y, x);
            case 6 -> upright.getRGB(up, x);
            case 7 -> upright.getRGB(up, right);
            case 8 -> upright.getRGB(y, right);
            default -> upright.getRGB(x, y);
          };
        });
  }

  private static byte[] png(BufferedImage image) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try {
      ImageIO.write(image, "png", out);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return out.toByteArray();
  }

  private static byte[] jpeg(BufferedImage image) {
    return jpeg(new IIOImage(image, null, null), false);
  }

  /** A red photo. The Adobe segment says the four components are CMYK. */
  private static byte[] cmykJpeg(int side, boolean progressive) {
    WritableRaster raster =
        Raster.createInterleavedRaster(DataBuffer.TYPE_BYTE, side, side, 4, null);
    byte[] data = ((DataBufferByte) raster.getDataBuffer()).getData();
    for (int i = 0; i < data.length; i += 4) {
      data[i] = (byte) 255;
      data[i + 3] = (byte) 255;
    }
    byte[] adobe =
        concat("Adobe".getBytes(StandardCharsets.US_ASCII), bytes(0, 100, 0, 0, 0, 0, 0));
    return insertAfterStart(
        jpeg(new IIOImage(raster, null, null), progressive), segment(0xEE, adobe));
  }

  /** At quality 1, so that colours stay sharp. */
  private static byte[] jpeg(IIOImage image, boolean progressive) {
    ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (var stream = new MemoryCacheImageOutputStream(out)) {
      writer.setOutput(stream);
      ImageWriteParam param = writer.getDefaultWriteParam();
      param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
      param.setCompressionQuality(1);
      if (progressive) {
        param.setProgressiveMode(ImageWriteParam.MODE_DEFAULT);
      }
      writer.write(null, image, param);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } finally {
      writer.dispose();
    }
    return out.toByteArray();
  }

  /**
   * A grey lossy WebP of any size: Java has no WebP writer. After the frame's header, zeros decode
   * as the simplest choice for every block.
   */
  private static byte[] greyWebp(int side) {
    int firstPartition = 500_000;
    byte[] frame = new byte[2_500_000];
    ByteBuffer.wrap(frame)
        .order(ByteOrder.LITTLE_ENDIAN)
        .putInt(1 << 4 | firstPartition << 5) // a key frame to show
        .position(3)
        .put(bytes(0x9D, 0x01, 0x2A))
        .putShort((short) side)
        .putShort((short) side);
    return WebpBytes.webp(WebpBytes.chunk("VP8 ", frame));
  }

  private static byte[] greyAlphaPng(int grey, int alpha) {
    var model =
        new ComponentColorModel(
            ColorSpace.getInstance(ColorSpace.CS_GRAY), true, false, 3, DataBuffer.TYPE_BYTE);
    WritableRaster raster = model.createCompatibleWritableRaster(8, 8);
    for (int i = 0; i < 64; i++) {
      raster.setPixel(i % 8, i / 8, new int[] {grey, alpha});
    }
    return png(new BufferedImage(model, raster, false, null));
  }

  /** A profile, then this many megabytes of zeros, compressed as they are written. */
  private static byte[] iccp(byte[] profile, int megabytes) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (DeflaterOutputStream deflate = new DeflaterOutputStream(out)) {
      deflate.write(profile);
      byte[] megabyte = new byte[1024 * 1024];
      for (int i = 0; i < megabytes; i++) {
        deflate.write(megabyte);
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return PngBytes.chunk("iCCP", concat(bytes('p', 0, 0), out.toByteArray()));
  }

  /** The PNG with this chunk after its header, which ends at byte 33. */
  private static byte[] withChunk(byte[] png, byte[] chunk) {
    return concat(Arrays.copyOf(png, 33), chunk, Arrays.copyOfRange(png, 33, png.length));
  }

  private static byte[] withoutTags() {
    byte[] profile = srgbProfile();
    ByteBuffer.wrap(profile).putInt(128, 0);
    return profile;
  }

  private static BufferedImage decode(byte[] jpeg) {
    try {
      return Objects.requireNonNull(ImageIO.read(new ByteArrayInputStream(jpeg)));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** The markers of the segments up to the first scan. */
  private static List<Integer> markers(byte[] jpeg) {
    List<Integer> markers = new ArrayList<>();
    ByteBuffer file = ByteBuffer.wrap(jpeg).position(2);
    int marker = 0;
    while (marker != 0xDA) {
      marker = file.getShort() & 0xFF;
      markers.add(marker);
      int length = file.getShort();
      file.position(file.position() + length - 2);
    }
    return markers;
  }

  private static int indexOf(byte[] bytes, byte[] wanted) {
    return new String(bytes, StandardCharsets.ISO_8859_1)
        .indexOf(new String(wanted, StandardCharsets.ISO_8859_1));
  }
}
