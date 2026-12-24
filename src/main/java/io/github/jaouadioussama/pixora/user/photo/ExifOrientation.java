package io.github.jaouadioussama.pixora.user.photo;

import com.drew.imaging.ImageProcessingException;
import com.drew.imaging.jpeg.JpegProcessingException;
import com.drew.imaging.jpeg.JpegSegmentReader;
import com.drew.imaging.jpeg.JpegSegmentType;
import com.drew.imaging.png.PngChunk;
import com.drew.imaging.png.PngChunkReader;
import com.drew.imaging.png.PngChunkType;
import com.drew.imaging.png.PngProcessingException;
import com.drew.imaging.tiff.TiffProcessingException;
import com.drew.imaging.tiff.TiffReader;
import com.drew.lang.ByteArrayReader;
import com.drew.lang.RandomAccessReader;
import com.drew.lang.SequentialByteArrayReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifDirectoryBase;
import com.drew.metadata.exif.ExifTiffHandler;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * A photo's orientation (tag 0x0112), from its EXIF block only (ADR-0030, section 4, step 6):
 * metadata-extractor's whole-file readers inflate compressed PNG text without a limit. A photo
 * without the tag, or with a block that can't be read, is upright.
 */
final class ExifOrientation {

  private static final int UPRIGHT = 1;
  private static final int LAST = 8;

  /** What comes before the TIFF block in a JPEG, and in some WebP files. */
  private static final byte[] PREFIX = "Exif\0\0".getBytes(StandardCharsets.US_ASCII);

  private ExifOrientation() {}

  static int of(PhotoFormat format, byte[] checked) {
    try {
      byte[] block =
          switch (format) {
            case JPEG -> ofJpeg(checked);
            case PNG -> ofPng(checked);
            case WEBP -> WebpStructure.exif(checked);
          };
      return block == null ? UPRIGHT : read(block);
    } catch (ImageProcessingException | IOException | RuntimeException e) {
      return UPRIGHT;
    }
  }

  private static byte @Nullable [] ofJpeg(byte[] file) throws JpegProcessingException, IOException {
    var segments =
        JpegSegmentReader.readSegments(
            new SequentialByteArrayReader(file), List.of(JpegSegmentType.APP1));
    for (byte[] segment : segments.getSegments(JpegSegmentType.APP1)) {
      if (PhotoFormat.hasAt(segment, 0, PREFIX)) {
        return segment;
      }
    }
    return null;
  }

  private static byte @Nullable [] ofPng(byte[] file) throws PngProcessingException, IOException {
    // This reader checks a chunk's length against the file before it allocates it.
    Iterator<PngChunk> chunks =
        new PngChunkReader()
            .extract(new SequentialByteArrayReader(file), Set.of(PngChunkType.eXIf))
            .iterator();
    return chunks.hasNext() ? chunks.next().getBytes() : null;
  }

  private static int read(byte[] block) throws TiffProcessingException, IOException {
    int start = PhotoFormat.hasAt(block, 0, PREFIX) ? PREFIX.length : 0;
    OrientationHandler handler = new OrientationHandler();
    new TiffReader().processTiff(new ByteArrayReader(block, start), handler, 0);
    return handler.orientation;
  }

  /**
   * {@code ExifReader}'s handler, kept to the one value we need. {@code ExifReader} itself copies
   * every value of the block, and entries can share their bytes, so a block that fits in one JPEG
   * segment can fill the heap.
   */
  private static final class OrientationHandler extends ExifTiffHandler {

    private int orientation = UPRIGHT;

    OrientationHandler() {
      super(new Metadata(), null, 0);
    }

    /** Answering {@code true} for every entry keeps the library from copying its value. */
    @Override
    public boolean customProcessTag(
        int tagOffset,
        Set<Integer> processedIfdOffsets,
        int tiffHeaderOffset,
        RandomAccessReader reader,
        int tagId,
        int byteCount)
        throws IOException {
      // The tag is one short.
      if (tagId == ExifDirectoryBase.TAG_ORIENTATION && byteCount == 2) {
        int value = reader.getUInt16(tagOffset);
        if (value >= UPRIGHT && value <= LAST) {
          orientation = value;
        }
      }
      return true;
    }

    @Override
    public boolean tryEnterSubIfd(int tagId) {
      return false;
    }

    @Override
    public boolean hasFollowerIfd() {
      return false;
    }

    // The library would keep one message for each broken entry.
    @Override
    public void warn(String message) {}

    @Override
    public void error(String message) {}
  }
}
