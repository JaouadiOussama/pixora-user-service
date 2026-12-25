package io.github.jaouadioussama.pixora.user.photo;

import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.bytes;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.concat;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.insertAfterStart;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.repeat;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.segment;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.srgbProfile;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.withDeclaredSize;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Named.named;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import io.github.jaouadioussama.pixora.user.photo.PhotoRenderer.ProfileJpegs;
import java.awt.Color;
import java.awt.color.ColorSpace;
import java.awt.color.ICC_Profile;
import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferByte;
import java.awt.image.Raster;
import java.awt.image.WritableRaster;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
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
  void shouldKeepExactlyTheRequestedSquare() throws IOException {
    byte[] file = png(image(300, 200, (x, y) -> quadrants(x - 100, y - 40, 80)));

    ProfileJpegs jpegs = render(file, new Crop(100, 40, 80));

    assertQuadrants(jpegs.large(), 400, 4);
    assertQuadrants(jpegs.small(), 128, 4);
  }

  @ParameterizedTest
  @ValueSource(ints = {1, 2, 3, 4, 5, 6, 7, 8})
  void shouldTurnThePhotoUprightAndDropItsMetadata(int orientation) throws IOException {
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
        arguments(named("WebP", WebpBytes.webp(WebpBytes.image())), 16, 0xC71D1E),
        arguments(named("WebP over 22 megapixels", large), 4_600, 0xC71D1E),
        // Red: no cyan, all magenta and yellow. Adobe stores CMYK inverted.
        arguments(named("CMYK JPEG", cmykJpeg(64, false)), 64, RED),
        arguments(named("CMYK JPEG with a print profile over 1 MB", printCmyk), 64, RED),
        // The largest files, in the service's heap.
        arguments(
            named("50 MP progressive CMYK JPEG", cmykJpeg(LARGEST_SIDE, true)), LARGEST_SIDE, RED),
        arguments(named("50 MP lossy WebP", greyWebp(LARGEST_SIDE)), LARGEST_SIDE, 0x848484));
  }

  @ParameterizedTest
  @MethodSource("photos")
  void shouldMakeBothSizes(byte[] file, int side, int colour) throws IOException {
    ProfileJpegs jpegs = render(file, new Crop(0, 0, side));

    for (byte[] jpeg : List.of(jpegs.large(), jpegs.small())) {
      int width = decode(jpeg).getWidth();
      assertThat(width).isEqualTo(jpeg == jpegs.large() ? 400 : 128);
      assertThat(decode(jpeg).getHeight()).isEqualTo(width);
      assertColour(jpeg, width / 2, width / 2, colour);
    }
  }

  static Stream<Arguments> transparentPngs() throws IOException {
    byte[] clearPalette =
        greyPng(
            8,
            3,
            bytes(0, 0, 0, 0, 0, 0, 0, 0),
            iccp(greyProfile(), 0),
            PngBytes.chunk("PLTE", bytes(128, 128, 128)),
            PngBytes.chunk("tRNS", bytes(0)));
    BufferedImage clear = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
    byte[] halfClear = greyPng(8, 4, repeat(bytes(0, 128), 8));
    return Stream.of(
        arguments(named("clear", png(clear)), WHITE),
        arguments(named("half clear black", halfClear), 0x7F7F7F),
        arguments(named("grey palette with a grey profile", clearPalette), WHITE));
  }

  @ParameterizedTest
  @MethodSource("transparentPngs")
  void shouldPutTransparencyOnWhite(byte[] file, int expected) throws IOException {
    assertColour(render(file, new Crop(0, 0, 8)).large(), 200, 200, expected);
  }

  static Stream<Arguments> greys() throws IOException {
    byte[] png = greyPng(8, 0, repeat(bytes(128), 8));
    byte[] jpeg = jpeg(decode(png));
    byte[] sixteenBits = greyPng(16, 0, repeat(bytes(0x80, 0), 8));
    byte[] profiled = insertAfterStart(jpeg, JpegBytes.iccSegment(1, 1, greyProfile()));
    // 4 bits a pixel, all 8 of 15: a level of 136, which Java reads as a palette.
    byte[] pixels = bytes(0x88, 0x88, 0x88, 0x88);
    byte[] grey = iccp(greyProfile(), 0);
    byte[] rgb = iccp(ICC_Profile.getInstance(ColorSpace.CS_LINEAR_RGB).getData(), 0);
    // Without a profile the level stays: Java would take it as linear light, which gives 188.
    return Stream.of(
        arguments(named("JPEG", jpeg), 0x808080),
        arguments(named("PNG", png), 0x808080),
        arguments(named("16-bit PNG", sixteenBits), 0x808080),
        arguments(named("JPEG with a grey profile", profiled), 0x929292),
        arguments(named("4-bit PNG with a grey profile", greyPng(4, 0, pixels, grey)), 0x9A9A9A),
        arguments(named("4-bit PNG with an RGB profile", greyPng(4, 0, pixels, rgb)), 0xC1C1C1));
  }

  @ParameterizedTest
  @MethodSource("greys")
  void shouldGiveAGreyPhotoItsLevel(byte[] file, int expected) throws IOException {
    assertColour(render(file, new Crop(0, 0, 8)).large(), 200, 200, expected);
  }

  static Stream<Arguments> pngProfiles() throws IOException {
    // In linear light, 128 is sRGB 188.
    byte[] linear = ICC_Profile.getInstance(ColorSpace.CS_LINEAR_RGB).getData();
    byte[] overstated = withDeclaredSize(linear, linear.length + 1);
    return Stream.of(
        arguments(named("usable", iccp(linear, 0)), 0xBCBCBC),
        arguments(named("declaring too much", iccp(overstated, 0)), 0x808080),
        // Read whole, this would exhaust the heap.
        arguments(named("inflating past the heap", iccp(linear, 600)), 0x808080));
  }

  @ParameterizedTest
  @MethodSource("pngProfiles")
  void shouldApplyAPngProfileOnlyWhenItIsUsable(byte[] chunk, int expected) throws IOException {
    byte[] file = withChunk(png(image(8, 8, (x, y) -> 0x808080)), chunk);

    assertColour(render(file, new Crop(0, 0, 8)).large(), 200, 200, expected);
  }

  @Test
  void shouldScaleASmallSquareUp() throws IOException {
    ProfileJpegs jpegs = render(png(image(9, 9, (x, y) -> BLUE)), new Crop(4, 4, 1));

    assertColour(jpegs.large(), 0, 0, BLUE);
    assertColour(jpegs.large(), 399, 399, BLUE);
  }

  @Test
  void shouldAverageAFinePatternWhenScalingDown() throws IOException {
    byte[] file = png(image(1_100, 1_100, (x, y) -> x % 2 == 0 ? 0 : WHITE));

    BufferedImage small = decode(render(file, new Crop(0, 0, 1_100)).small());

    for (int x = 2; x < 126; x++) {
      assertThat(new Color(small.getRGB(x, 64)).getRed()).isBetween(112, 144);
    }
  }

  static Stream<Named<byte[]>> damaged() throws IOException {
    Random random = new Random(1);
    BufferedImage noise = image(64, 64, (x, y) -> random.nextInt(0x1000000));
    byte[] jpeg = jpeg(noise);
    int data = indexOf(jpeg, bytes(0xFF, 0xDA)) + 14;
    byte[] png = png(noise);
    byte[] allOnes = repeat(bytes(0xFF, 0x00), 2_000);
    byte[] palette = png(new BufferedImage(16, 16, BufferedImage.TYPE_BYTE_INDEXED));
    return Stream.of(
        named("a cut-off JPEG", Arrays.copyOf(jpeg, (data + jpeg.length) / 2)),
        named("a corrupt JPEG", concat(Arrays.copyOf(jpeg, data), allOnes, JpegBytes.EOI)),
        named("a cut-off PNG", Arrays.copyOf(png, png.length / 2)),
        // The header is right, the data stops after it.
        named("a cut-off WebP", WebpBytes.webp(WebpBytes.image(16, 16))),
        named("a JPEG with an empty DQT", insertAfterStart(jpeg, segment(0xDB, bytes()))),
        named("a huge image in a tiny file", WebpBytes.webp(WebpBytes.image(5_000, 5_000))),
        // Java loads a profile without tags, but can't convert with it.
        named("a PNG profile that can't convert", withChunk(png, iccp(withoutTags(), 0))),
        named("a colour palette with a grey profile", withChunk(palette, iccp(greyProfile(), 0))));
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
  private static void assertQuadrants(byte[] jpeg, int side, int near) throws IOException {
    int far = side - 1 - near;
    assertThat(decode(jpeg).getWidth()).isEqualTo(side);
    assertColour(jpeg, near, near, RED);
    assertColour(jpeg, far, near, GREEN);
    assertColour(jpeg, near, far, BLUE);
    assertColour(jpeg, far, far, WHITE);
  }

  private static void assertColour(byte[] jpeg, int x, int y, int expected) throws IOException {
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

  private static byte[] png(BufferedImage image) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, "png", out);
    return out.toByteArray();
  }

  private static byte[] jpeg(BufferedImage image) throws IOException {
    return jpeg(new IIOImage(image, null, null), false);
  }

  /** A red photo. The Adobe segment says the four components are CMYK. */
  private static byte[] cmykJpeg(int side, boolean progressive) throws IOException {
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
  private static byte[] jpeg(IIOImage image, boolean progressive) throws IOException {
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

  /** An 8 x 8 PNG of this depth and colour type, every row holding the same bytes. */
  private static byte[] greyPng(int depth, int colourType, byte[] row, byte[]... chunks)
      throws IOException {
    return concat(
        PngBytes.SIGNATURE,
        PngBytes.chunk("IHDR", bytes(0, 0, 0, 8, 0, 0, 0, 8, depth, colourType, 0, 0, 0)),
        concat(chunks),
        PngBytes.chunk("IDAT", deflate(repeat(concat(bytes(0), row), 8), 0)),
        PngBytes.chunk("IEND", bytes()));
  }

  /**
   * Java's grey profile with a gamma of 1.8, so that the JPEG reader doesn't take it for its own.
   */
  private static byte[] greyProfile() {
    byte[] profile = ICC_Profile.getInstance(ColorSpace.CS_GRAY).getData();
    int curve = indexOf(profile, "curv".getBytes(StandardCharsets.US_ASCII));
    ByteBuffer.wrap(profile).putShort(curve + 12, (short) 0x01CD);
    return profile;
  }

  private static byte[] iccp(byte[] profile, int zeroMegabytes) throws IOException {
    return PngBytes.chunk("iCCP", concat(bytes('p', 0, 0), deflate(profile, zeroMegabytes)));
  }

  /** The data, then this many megabytes of zeros, compressed as they are written. */
  private static byte[] deflate(byte[] data, int zeroMegabytes) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (DeflaterOutputStream deflate = new DeflaterOutputStream(out)) {
      deflate.write(data);
      byte[] megabyte = new byte[1024 * 1024];
      for (int i = 0; i < zeroMegabytes; i++) {
        deflate.write(megabyte);
      }
    }
    return out.toByteArray();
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

  private static BufferedImage decode(byte[] file) throws IOException {
    return Objects.requireNonNull(ImageIO.read(new ByteArrayInputStream(file)));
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
