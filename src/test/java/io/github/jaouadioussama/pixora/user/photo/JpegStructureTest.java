package io.github.jaouadioussama.pixora.user.photo;

import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.EOI;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.SOI;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.bytes;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.concat;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.frame;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.iccSegment;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.iccSegments;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.insertAfterStart;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.jpeg;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.photo;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.repeat;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.scan;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.segment;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.srgbProfile;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.withDeclaredSize;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import java.util.Arrays;
import java.util.Random;
import java.util.stream.Stream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

class JpegStructureTest {

  private static final byte[] FRAME = frame(0xC0, 8, 8);
  private static final byte[] COMMENT = segment(0xFE, bytes(1, 2, 3));

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void shouldPassARealPhotoUnchangedWhenItIsBaselineOrProgressive(boolean progressive) {
    byte[] file = photo(progressive);

    assertThat(JpegStructure.check(file)).isSameAs(file);
  }

  @ParameterizedTest
  @ValueSource(ints = {0xC0, 0xC1, 0xC2})
  void shouldPassWhenTheFrameIsBaselineExtendedOrProgressive(int marker) {
    byte[] file = concat(SOI, frame(marker, 8, 8), scan(), EOI);

    assertThat(JpegStructure.check(file)).isSameAs(file);
  }

  @Test
  void shouldPassWhenEveryAllowedSegmentAndFillBytesArePresent() {
    byte[] file =
        jpeg(
            segment(0xE0, bytes(1)),
            segment(0xEF, bytes()),
            bytes(0xFF, 0xFF),
            COMMENT,
            segment(0xDB, bytes(0)),
            segment(0xC4, bytes(0)),
            segment(0xDD, bytes(0, 4)));

    assertThat(JpegStructure.check(file)).isSameAs(file);
  }

  static Stream<Named<byte[]>> refusedFiles() {
    return Stream.of(
        Named.of("lossless", concat(SOI, frame(0xC3, 7000, 7000), scan(), EOI)),
        Named.of("differential frame", concat(SOI, frame(0xC5, 8, 8), scan(), EOI)),
        Named.of("arithmetic frame", concat(SOI, frame(0xC9, 8, 8), scan(), EOI)),
        Named.of("TEM", jpeg(bytes(0xFF, 0x01))),
        Named.of("TEM between scans", concat(SOI, FRAME, scan(), bytes(0xFF, 0x01), scan(), EOI)),
        Named.of("restart marker among the headers", jpeg(bytes(0xFF, 0xD0))),
        Named.of("second start of image", jpeg(SOI)),
        Named.of("second frame header", jpeg(FRAME)),
        Named.of("frame header between scans", concat(SOI, FRAME, scan(), FRAME, scan(), EOI)),
        Named.of("stray byte", jpeg(COMMENT, bytes(0x00))),
        Named.of("stray byte between scans", concat(SOI, FRAME, scan(), COMMENT, bytes(0), EOI)),
        Named.of("length under 2", jpeg(bytes(0xFF, 0xFE, 0x00, 0x01))),
        // Any byte may follow a scan's segment, so only the length rule refuses this one.
        Named.of(
            "scan with a length under 2",
            concat(SOI, FRAME, bytes(0xFF, 0xDA, 0x00, 0x01, 0x12), EOI)),
        Named.of("length past the end", concat(SOI, bytes(0xFF, 0xFE, 0x00, 0x09, 0x01))),
        Named.of("cut off inside a length", concat(SOI, bytes(0xFF, 0xFE, 0x00))),
        Named.of("no scan", concat(SOI, FRAME, EOI)),
        Named.of("no scan and cut off", concat(SOI, FRAME)),
        Named.of("scan before the frame header", concat(SOI, scan(), FRAME, EOI)),
        Named.of("only the start", SOI),
        Named.of("no start of image", concat(FRAME, scan(), EOI)));
  }

  @ParameterizedTest
  @MethodSource("refusedFiles")
  void shouldRefuseWhenTheStructureIsNotAllowed(byte[] file) {
    assertRefused(file);
  }

  @Test
  void shouldPassWhenThereAre100Scans() {
    byte[] file = concat(SOI, frame(0xC2, 8, 8), repeat(scan(), 100), EOI);

    assertThat(JpegStructure.check(file)).isSameAs(file);
  }

  @Test
  void shouldRefuseWhenThereAre101Scans() {
    assertRefused(concat(SOI, frame(0xC2, 8, 8), repeat(scan(), 101), EOI));
  }

  /** {@code DHT} and {@code DQT}. */
  @ParameterizedTest
  @ValueSource(ints = {0xC4, 0xDB})
  void shouldPassWhenThereAre100TableSegmentsBeforeTheFirstScan(int marker) {
    byte[] file = jpeg(repeat(segment(marker, bytes()), 100));

    assertThat(JpegStructure.check(file)).isSameAs(file);
  }

  @ParameterizedTest
  @ValueSource(ints = {0xC4, 0xDB})
  void shouldRefuseWhenThereAre101TableSegmentsBeforeTheFirstScan(int marker) {
    byte[] table = segment(marker, bytes());

    // Those before and after the frame header count together.
    assertRefused(concat(SOI, repeat(table, 50), FRAME, repeat(table, 51), scan(), EOI));
  }

  @Test
  void shouldCountEachKindOfTableOnItsOwn() {
    byte[] file = jpeg(repeat(segment(0xC4, bytes()), 100), repeat(segment(0xDB, bytes()), 100));

    assertThat(JpegStructure.check(file)).isSameAs(file);
  }

  @ParameterizedTest
  @ValueSource(ints = {0xC4, 0xDB})
  void shouldNotCountTheTableSegmentsAfterTheFirstScan(int marker) {
    byte[] tables = repeat(segment(marker, bytes()), 101);
    byte[] file = concat(SOI, FRAME, scan(), tables, scan(), EOI);

    assertThat(JpegStructure.check(file)).isSameAs(file);
  }

  @Test
  void shouldPassWhenThereAre1000App1AndApp2Segments() {
    // The one after the end of the image does not count.
    byte[] file = concat(withApp1AndApp2(500, 500), segment(0xE1, bytes()));

    assertThat(JpegStructure.check(file)).isSameAs(file);
  }

  /** Neither kind, and neither side of the first scan, has more than 1,000 on its own. */
  @ParameterizedTest
  @CsvSource({"501, 500", "500, 501", "1001, 0", "0, 1001"})
  void shouldRefuseWhenThereAre1001App1AndApp2Segments(int beforeTheScan, int afterIt) {
    assertRefused(withApp1AndApp2(beforeTheScan, afterIt));
  }

  /** Empty {@code APP1} and {@code APP2} segments in turn, so none holds EXIF. */
  private static byte[] withApp1AndApp2(int beforeTheScan, int afterIt) {
    return concat(
        SOI, app1AndApp2(beforeTheScan), FRAME, scan(), app1AndApp2(afterIt), scan(), EOI);
  }

  private static byte[] app1AndApp2(int count) {
    byte[][] segments = new byte[count][];
    Arrays.setAll(segments, i -> segment(i % 2 == 0 ? 0xE1 : 0xE2, bytes()));
    return concat(segments);
  }

  @Test
  void shouldNotCountTheBytesAfterTheEndOfTheImage() {
    byte[] video = repeat(scan(), 200);
    byte[] file = concat(jpeg(), video);

    assertThat(JpegStructure.check(file)).isSameAs(file);
  }

  @Test
  void shouldRefuseWhenScansHideBehindAnEndMarkerInsideAComment() {
    byte[] comment = segment(0xFE, EOI);

    assertRefused(concat(SOI, FRAME, scan(), comment, repeat(scan(), 100), EOI));
  }

  @ParameterizedTest
  @ValueSource(ints = {0, 1, 2})
  void shouldPassWhenTheFileIsCutOffAfterAScan(int bytesOfTheEndKept) {
    byte[] file = concat(SOI, FRAME, scan(), COMMENT, Arrays.copyOf(EOI, bytesOfTheEndKept));

    assertThat(JpegStructure.check(file)).isSameAs(file);
  }

  @Test
  void shouldKeepAProfileWhenItIsUsable() {
    byte[] file = jpeg(iccSegment(1, 1, srgbProfile()));

    assertThat(JpegStructure.check(file)).isSameAs(file);
  }

  @Test
  void shouldKeepAProfileWhenItIsSplitOverSegments() {
    byte[] file = jpeg(iccSegments(srgbProfile(), 3));

    assertThat(JpegStructure.check(file)).isSameAs(file);
  }

  static Stream<Named<byte[][]>> unusableProfiles() {
    byte[] profile = srgbProfile();
    byte[][] chunks = iccSegments(profile, 3);
    byte[] huge = withDeclaredSize(profile, 2 * 1024 * 1024);
    return Stream.of(
        Named.of("declared size under 128", one(withDeclaredSize(profile, 127))),
        Named.of("declared size over 1 MB", iccSegments(Arrays.copyOf(huge, 2 * 1024 * 1024), 40)),
        Named.of("declared size larger than the data", one(huge)),
        Named.of("rejected by Java", one(withDeclaredSize(new byte[200], 200))),
        Named.of("missing chunk", new byte[][] {chunks[0], chunks[2]}),
        Named.of("repeated chunk", new byte[][] {chunks[0], chunks[1], chunks[1]}),
        Named.of("extra chunk", new byte[][] {chunks[0], chunks[1], chunks[2], chunks[0]}),
        Named.of("chunk number 0", new byte[][] {iccSegment(0, 1, profile)}),
        Named.of("chunk number past the count", new byte[][] {iccSegment(2, 1, profile)}),
        Named.of(
            "counts that differ",
            new byte[][] {iccSegment(1, 2, profile), iccSegment(2, 3, bytes(0))}),
        Named.of("no chunk number", new byte[][] {segment(0xE2, "ICC_PROFILE\0".getBytes())}),
        Named.of("only the name", new byte[][] {segment(0xE2, "ICC_PROFILE".getBytes())}),
        Named.of("no 00 after the name", new byte[][] {otherByteAfterTheName(profile)}),
        Named.of(
            "no 00 after the name in one segment",
            new byte[][] {iccSegment(1, 1, profile), otherByteAfterTheName(profile)}));
  }

  @ParameterizedTest
  @MethodSource("unusableProfiles")
  void shouldDropEveryProfileSegmentWhenTheProfileIsUnusable(byte[][] segments) {
    byte[] file = jpeg(COMMENT, concat(segments), COMMENT);

    assertThat(JpegStructure.check(file)).isEqualTo(jpeg(COMMENT, COMMENT));
  }

  @Test
  void shouldDropTheProfileWhenASegmentOfItFollowsTheFirstScan() {
    byte[][] chunks = iccSegments(srgbProfile(), 2);
    byte[] file = concat(SOI, chunks[0], FRAME, scan(), chunks[1], scan(), EOI);

    assertThat(JpegStructure.check(file)).isEqualTo(concat(SOI, FRAME, scan(), scan(), EOI));
  }

  @Test
  void shouldKeepTheOtherSegmentsOfTheSameKindWhenTheProfileIsDropped() {
    byte[] other = segment(0xE2, "MPF\0".getBytes());
    byte[] bad = iccSegment(1, 1, new byte[4]);

    byte[] checked = JpegStructure.check(concat(jpeg(other, bytes(0xFF), bad), bad));

    assertThat(checked).isEqualTo(concat(jpeg(other, bytes(0xFF)), bad));
  }

  @Test
  void shouldEndInAResultOrARefusalWhenTheFileIsTruncated() {
    byte[] file = insertAfterStart(photo(true), iccSegments(srgbProfile(), 3));

    for (int length = 0; length <= file.length; length++) {
      checkOrRefuse(Arrays.copyOf(file, length));
    }
  }

  @Test
  void shouldEndInAResultOrARefusalWhenTheFileIsRandom() {
    Random random = new Random(1);
    byte[] photo = insertAfterStart(photo(true), iccSegment(1, 1, srgbProfile()));
    for (int i = 0; i < 20_000; i++) {
      byte[] mutated = photo.clone();
      for (int change = random.nextInt(8); change >= 0; change--) {
        // Markers and lengths are where a change matters.
        int value = random.nextBoolean() ? 0xFF : random.nextInt(256);
        mutated[random.nextInt(mutated.length)] = (byte) value;
      }
      checkOrRefuse(mutated);

      byte[] noise = new byte[random.nextInt(64)];
      random.nextBytes(noise);
      checkOrRefuse(concat(SOI, noise));
    }
  }

  private static byte[][] one(byte[] profile) {
    return new byte[][] {iccSegment(1, 1, profile)};
  }

  private static byte[] otherByteAfterTheName(byte[] profile) {
    byte[] segment = iccSegment(1, 1, profile);
    segment[4 + "ICC_PROFILE".length()] = 'X';
    return segment;
  }

  private static void checkOrRefuse(byte[] file) {
    try {
      assertThat(JpegStructure.check(file)).isNotNull();
    } catch (ProblemException refusal) {
      assertThat(refusal.code()).isEqualTo("PHOTO_UNSUPPORTED");
    }
  }

  private static void assertRefused(byte[] file) {
    assertThatThrownBy(() -> JpegStructure.check(file))
        .isInstanceOfSatisfying(
            ProblemException.class,
            refusal -> {
              assertThat(refusal.status()).isEqualTo(HttpStatus.BAD_REQUEST);
              assertThat(refusal.code()).isEqualTo("PHOTO_UNSUPPORTED");
              assertThat(refusal.detail()).isEqualTo("The file can't be used as a photo.");
            });
  }
}
