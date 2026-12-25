package io.github.jaouadioussama.pixora.user.photo;

import static io.github.jaouadioussama.pixora.user.photo.ExifBytes.ORIENTATION;
import static io.github.jaouadioussama.pixora.user.photo.ExifBytes.SHORT;
import static io.github.jaouadioussama.pixora.user.photo.ExifBytes.app1;
import static io.github.jaouadioussama.pixora.user.photo.ExifBytes.entry;
import static io.github.jaouadioussama.pixora.user.photo.ExifBytes.orientation;
import static io.github.jaouadioussama.pixora.user.photo.ExifBytes.tiff;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.bytes;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.concat;
import static io.github.jaouadioussama.pixora.user.photo.PhotoFormat.JPEG;
import static io.github.jaouadioussama.pixora.user.photo.PhotoFormat.PNG;
import static io.github.jaouadioussama.pixora.user.photo.PhotoFormat.WEBP;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Surefire runs the tests with {@code -Xmx512m}. */
class ExifOrientationTest {

  @ParameterizedTest
  @ValueSource(ints = {1, 2, 3, 4, 5, 6, 7, 8})
  void shouldReadTheOrientationOfEachFormat(int value) {
    byte[] tiff = orientation(value);

    assertThat(ExifOrientation.of(JPEG, ExifBytes.jpeg(tiff))).isEqualTo(value);
    assertThat(ExifOrientation.of(PNG, ExifBytes.png(tiff))).isEqualTo(value);
    assertThat(ExifOrientation.of(WEBP, ExifBytes.webp(tiff))).isEqualTo(value);
  }

  @Test
  void shouldReadALittleEndianBlockAndAWebpBlockWithTheJpegPrefix() {
    byte[] little =
        bytes('I', 'I', 42, 0, 8, 0, 0, 0, 1, 0, 0x12, 1, 3, 0, 1, 0, 0, 0, 6, 0, 0, 0, 0, 0, 0, 0);
    byte[] prefixed = concat("Exif\0\0".getBytes(StandardCharsets.US_ASCII), orientation(8));

    assertThat(ExifOrientation.of(PNG, ExifBytes.png(little))).isEqualTo(6);
    assertThat(ExifOrientation.of(WEBP, ExifBytes.webp(prefixed))).isEqualTo(8);
  }

  @Test
  void shouldSkipAnApp1SegmentThatIsNotExif() {
    byte[] xmp =
        JpegBytes.segment(
            0xE1, "http://ns.adobe.com/xap/1.0/\0".getBytes(StandardCharsets.US_ASCII));

    assertThat(ExifOrientation.of(JPEG, JpegBytes.jpeg(xmp, app1(orientation(3))))).isEqualTo(3);
  }

  @Test
  void shouldReadTheFirstExifBlockOnly() {
    byte[] first = orientation(3);
    byte[] second = orientation(6);
    byte[] jpeg = JpegBytes.jpeg(app1(first), app1(second));
    byte[] png = PngBytes.png(8, 8, PngBytes.chunk("eXIf", first), PngBytes.chunk("eXIf", second));
    byte[] webp =
        WebpBytes.webp(
            WebpBytes.image(), WebpBytes.chunk("EXIF", first), WebpBytes.chunk("EXIF", second));

    assertThat(ExifOrientation.of(JPEG, jpeg)).isEqualTo(3);
    assertThat(ExifOrientation.of(PNG, png)).isEqualTo(3);
    assertThat(ExifOrientation.of(WEBP, webp)).isEqualTo(3);
  }

  @Test
  void shouldBeUprightWithoutAnExifBlock() {
    assertThat(ExifOrientation.of(JPEG, JpegBytes.photo(false))).isEqualTo(1);
    assertThat(ExifOrientation.of(PNG, PngBytes.png(8, 8))).isEqualTo(1);
    assertThat(ExifOrientation.of(WEBP, WebpBytes.webp(WebpBytes.image()))).isEqualTo(1);
  }

  static Stream<Named<byte[]>> unreadable() {
    return Stream.of(
        Named.of("empty", new byte[0]),
        Named.of("not TIFF", "not an EXIF block".getBytes(StandardCharsets.US_ASCII)),
        Named.of("cut off", bytes('M', 'M', 0, 42, 0, 0, 0, 8, 0, 1, 1)),
        Named.of("only the JPEG prefix", "Exif\0\0".getBytes(StandardCharsets.US_ASCII)),
        Named.of("a directory past the end", bytes('M', 'M', 0, 42, 0x7F, 0, 0, 0)),
        Named.of("no orientation tag", tiff(entry(0x0100, SHORT, 1, 6 << 16))),
        Named.of("orientation 0", orientation(0)),
        Named.of("orientation 9", orientation(9)),
        Named.of("a long instead of a short", tiff(entry(ORIENTATION, 4, 1, 6 << 16))));
  }

  @ParameterizedTest
  @MethodSource("unreadable")
  void shouldBeUprightWhenTheExifBlockCantBeRead(byte[] tiff) {
    assertThat(ExifOrientation.of(PNG, ExifBytes.png(tiff))).isEqualTo(1);
    assertThat(ExifOrientation.of(WEBP, ExifBytes.webp(tiff))).isEqualTo(1);
    assertThat(ExifOrientation.of(JPEG, ExifBytes.jpeg(tiff))).isEqualTo(1);
  }

  /** Both say 3 in the first directory, and 6 in a second one. */
  static Stream<Named<byte[]>> secondDirectories() {
    byte[] first = entry(ORIENTATION, SHORT, 1, 3 << 16);
    byte[] second =
        concat(bytes(0, 1), entry(ORIENTATION, SHORT, 1, 6 << 16), new byte[4]); // one entry
    return Stream.of(
        Named.of(
            "the next one, for the thumbnail",
            concat(bytes('M', 'M', 0, 42, 0, 0, 0, 8, 0, 1), first, bytes(0, 0, 0, 26), second)),
        Named.of("the EXIF one", concat(tiff(first, entry(0x8769, 4, 1, 38)), second)));
  }

  @ParameterizedTest
  @MethodSource("secondDirectories")
  void shouldReadTheFirstDirectoryOnly(byte[] tiff) {
    assertThat(ExifOrientation.of(PNG, ExifBytes.png(tiff))).isEqualTo(3);
  }

  @Test
  void shouldNotCopyTheOtherValuesOfTheBlock() {
    // As large as one JPEG segment. Every entry points at the same 8,000 rationals.
    int entries = 5_000;
    ByteBuffer block = ByteBuffer.allocate(65_500);
    block.put(bytes('M', 'M', 0, 42, 0, 0, 0, 8)).putShort((short) (entries + 1));
    block.put(entry(ORIENTATION, SHORT, 1, 6 << 16));
    for (int i = 0; i < entries; i++) {
      block.put(entry(0x1000 + i, 5, 8_000, 8));
    }

    assertThat(ExifOrientation.of(JPEG, ExifBytes.jpeg(block.array()))).isEqualTo(6);
  }
}
