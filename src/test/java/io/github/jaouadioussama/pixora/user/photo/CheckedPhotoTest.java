package io.github.jaouadioussama.pixora.user.photo;

import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.EOI;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.SOI;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.bytes;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.concat;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.srgbProfile;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.withDeclaredSize;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.PROFILE;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.chunk;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.image;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.vp8x;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.webp;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import java.awt.Rectangle;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.stream.Stream;
import java.util.zip.DeflaterOutputStream;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Surefire runs the tests with {@code -Xmx512m}, so a reader that allocates the size a file
 * declares fails with an OutOfMemoryError.
 */
class CheckedPhotoTest {

  private static final Crop ONE_PIXEL = new Crop(0, 0, 1);
  private static final int HUGE = 0x7FFF_FF00;

  static Stream<Named<byte[]>> notPhotos() {
    return Stream.of(
        Named.of("an empty file", new byte[0]),
        Named.of("text", ascii("just some text, long enough to hold any header")),
        Named.of("GIF", concat(ascii("GIF89a"), bytes(8, 0, 8, 0, 0, 0, 0, 0x3B))),
        Named.of("PDF", ascii("%PDF-1.7\n%%EOF")),
        Named.of("TIFF", ExifBytes.orientation(1)),
        Named.of("a cut-off JPEG", bytes(0xFF, 0xD8, 0xFF)),
        Named.of("a JPEG cut off in its frame header", concat(SOI, bytes(0xFF, 0xC0, 0, 11, 8))),
        Named.of("a cut-off PNG signature", bytes(0x89, 'P', 'N', 'G')),
        Named.of("a PNG with a cut-off header", concat(PngBytes.SIGNATURE, bytes(0, 0, 0, 13))),
        Named.of("a cut-off WebP", ascii("RIFF\4\0\0\0WEBP")));
  }

  @ParameterizedTest
  @MethodSource("notPhotos")
  void shouldRefuseWhatIsNotAJpegPngOrWebp(byte[] file) {
    assertUnsupported(() -> CheckedPhoto.check(file, ONE_PIXEL));
  }

  static Stream<Named<byte[]>> badStructures() {
    byte[] hugeProfile = chunk("ICCP", withDeclaredSize(srgbProfile(), HUGE));
    return Stream.of(
        // The reader would allocate the profile's size before saying anything about the image.
        Named.of(
            "a lossless WebP with a huge profile",
            webp(vp8x(PROFILE, 16, 16), hugeProfile, chunk("VP8L", new byte[8]))),
        Named.of("a lossless JPEG", jpeg(0xC3, 16, 16)));
  }

  @ParameterizedTest
  @MethodSource("badStructures")
  void shouldNeverGiveAReaderAFileThatFailsItsStructureCheck(byte[] file) {
    assertUnsupported(() -> CheckedPhoto.check(file, ONE_PIXEL));
  }

  @Test
  void shouldRefuseAJpegFullOfEmptyTablesBeforeAReaderGetsIt() {
    // The reader would allocate a full table for each one, and run out of memory.
    byte[] tables = JpegBytes.repeat(JpegBytes.segment(0xC4, bytes()), 10_000);

    assertUnsupported(() -> CheckedPhoto.check(JpegBytes.jpeg(tables), ONE_PIXEL));
  }

  @Test
  void shouldGiveTheReaderTheCheckedBytes() {
    byte[] file =
        webp(vp8x(PROFILE, 16, 16), chunk("ICCP", withDeclaredSize(srgbProfile(), HUGE)), image());

    CheckedPhoto photo = CheckedPhoto.check(file, ONE_PIXEL);

    assertThat(photo.bytes()).isEqualTo(WebpStructure.check(file)).isNotEqualTo(file);
    assertThat(photo.format()).isEqualTo(PhotoFormat.WEBP);
    assertThat(photo.width()).isEqualTo(16);
  }

  static Stream<Named<byte[]>> tooLarge() {
    return Stream.of(
        Named.of("PNG over 50 megapixels", PngBytes.png(10_000, 5_001)),
        Named.of("JPEG over 50 megapixels", jpeg(0xC0, 10_000, 5_001)),
        Named.of("WebP over 50 megapixels", webpHeader(8_000, 8_000)),
        Named.of("49,000,000 x 1 PNG", PngBytes.png(49_000_000, 1)),
        Named.of("PNG 65,536 wide", PngBytes.png(65_536, 1)),
        Named.of("PNG 65,536 high", PngBytes.png(1, 65_536)),
        // The product overflows an int.
        Named.of("PNG of 65,535 x 65,535", PngBytes.png(65_535, 65_535)),
        // The JPEG reader reports a side of 0. The PNG reader throws on its own.
        Named.of("JPEG 0 wide", jpeg(0xC0, 0, 8)),
        Named.of("JPEG 0 high", jpeg(0xC0, 8, 0)));
  }

  @ParameterizedTest
  @MethodSource("tooLarge")
  void shouldRefuseASizeOverTheLimitsFromTheHeader(byte[] file) {
    assertUnsupported(() -> CheckedPhoto.check(file, ONE_PIXEL));
  }

  static Stream<Named<byte[]>> largest() {
    return Stream.of(
        Named.of("PNG of 50 megapixels", PngBytes.png(10_000, 5_000)),
        Named.of("JPEG of 50 megapixels", jpeg(0xC0, 5_000, 10_000)),
        Named.of("PNG 65,535 wide", PngBytes.png(65_535, 1)),
        Named.of("JPEG 65,535 high", jpeg(0xC0, 1, 65_535)));
  }

  @ParameterizedTest
  @MethodSource("largest")
  void shouldAcceptTheLargestSizes(byte[] file) {
    assertThat(CheckedPhoto.check(file, ONE_PIXEL).bytes()).isEqualTo(file);
  }

  @Test
  void shouldAcceptAndReadALossyWebpOver22Megapixels() throws IOException {
    CheckedPhoto photo =
        CheckedPhoto.check(resource("lossy-23-megapixels.webp"), new Crop(400, 0, 4_600));

    assertThat(photo.width()).isEqualTo(5_000);
    assertThat(photo.height()).isEqualTo(4_600);
    // The next step reads it with the same reader and stream.
    ImageReader reader = photo.format().reader(photo.bytes());
    try {
      // Without the length, the reader refuses large photos on a small heap.
      assertThat(((ImageInputStream) reader.getInput()).length()).isEqualTo(photo.bytes().length);
      ImageReadParam region = reader.getDefaultReadParam();
      region.setSourceRegion(new Rectangle(0, 0, 16, 16));
      assertThat(reader.read(0, region).getWidth()).isEqualTo(16);
    } finally {
      reader.dispose();
    }
  }

  @Test
  void shouldRefuseWhenTheReaderThrows() {
    byte[] profile = srgbProfile();
    ByteBuffer.wrap(profile).putInt(128, 0); // no tags: Java loads it, but can't convert with it
    assertThat(ColourProfile.isUsable(profile)).isTrue();

    byte[] file = webp(vp8x(PROFILE, 16, 16), chunk("ICCP", profile), image());

    assertUnsupported(() -> CheckedPhoto.check(file, ONE_PIXEL));
  }

  @Test
  void shouldNotInflateAPngTextBomb() throws IOException {
    ByteArrayOutputStream compressed = new ByteArrayOutputStream();
    try (DeflaterOutputStream deflate = new DeflaterOutputStream(compressed)) {
      byte[] megabyte = new byte[1024 * 1024];
      for (int i = 0; i < 600; i++) {
        deflate.write(megabyte);
      }
    }
    byte[] text = concat(ascii("Comment\0\0"), compressed.toByteArray());

    byte[] file = PngBytes.png(8, 8, PngBytes.chunk("zTXt", text));

    assertThat(CheckedPhoto.check(file, ONE_PIXEL).width()).isEqualTo(8);
  }

  @ParameterizedTest
  @CsvSource({"1, 10, 0", "2, 10, 0", "3, 10, 0", "4, 10, 0"})
  void shouldCheckTheCropAgainstTheStoredSizeWhenThePhotoIsNotTurned(int value, int x, int y) {
    byte[] file = landscape(value);

    assertThat(CheckedPhoto.check(file, new Crop(x, y, 30)).orientation()).isEqualTo(value);
    assertCropInvalid(() -> CheckedPhoto.check(file, new Crop(y, x, 30)));
  }

  @ParameterizedTest
  @CsvSource({"5, 0, 10", "6, 0, 10", "7, 0, 10", "8, 0, 10"})
  void shouldCheckTheCropAgainstTheUprightSizeWhenThePhotoIsTurned(int value, int x, int y) {
    byte[] file = landscape(value);

    CheckedPhoto photo = CheckedPhoto.check(file, new Crop(x, y, 30));

    assertThat(photo.width()).isEqualTo(40);
    assertThat(photo.height()).isEqualTo(30);
    // This square only fits the stored size.
    assertCropInvalid(() -> CheckedPhoto.check(file, new Crop(y, x, 30)));
  }

  @ParameterizedTest
  @CsvSource({"0, 0, 30", "10, 0, 30", "39, 29, 1"})
  void shouldAcceptACropUpToTheEdge(long x, long y, long size) {
    assertThat(CheckedPhoto.check(PngBytes.png(40, 30), new Crop(x, y, size))).isNotNull();
  }

  @ParameterizedTest
  @CsvSource({
    "11, 0, 30",
    "0, 1, 30",
    "0, 0, 31",
    "40, 0, 1",
    "-1, 0, 1",
    "0, -1, 1",
    "0, 0, 0",
    "0, 0, -1",
    "4294967296, 0, 1",
    "0, 4294967296, 1",
    "0, 0, 4294967297",
    "9223372036854775807, 0, 1",
    "0, 9223372036854775807, 1",
    "1, 1, 9223372036854775807"
  })
  void shouldRefuseACropThatDoesNotFit(long x, long y, long size) {
    assertCropInvalid(() -> CheckedPhoto.check(PngBytes.png(40, 30), new Crop(x, y, size)));
  }

  private static byte[] landscape(int orientation) {
    return PngBytes.png(40, 30, PngBytes.chunk("eXIf", ExifBytes.orientation(orientation)));
  }

  private static byte[] jpeg(int frameMarker, int width, int height) {
    return concat(SOI, JpegBytes.frame(frameMarker, width, height), JpegBytes.scan(), EOI);
  }

  private static byte[] webpHeader(int width, int height) {
    return webp(vp8x(0, width, height), image(width, height));
  }

  private static byte[] ascii(String text) {
    return text.getBytes(StandardCharsets.ISO_8859_1);
  }

  private static byte[] resource(String name) throws IOException {
    try (InputStream in = CheckedPhotoTest.class.getResourceAsStream("/photos/" + name)) {
      return Objects.requireNonNull(in).readAllBytes();
    }
  }

  private static void assertUnsupported(ThrowingCallable check) {
    assertRefused(check, "PHOTO_UNSUPPORTED");
  }

  private static void assertCropInvalid(ThrowingCallable check) {
    assertRefused(check, "PHOTO_CROP_INVALID");
  }

  private static void assertRefused(ThrowingCallable check, String code) {
    assertThatThrownBy(check)
        .isInstanceOfSatisfying(
            ProblemException.class,
            problem -> {
              assertThat(problem.code()).isEqualTo(code);
              assertThat(problem.status().value()).isEqualTo(400);
            });
  }
}
