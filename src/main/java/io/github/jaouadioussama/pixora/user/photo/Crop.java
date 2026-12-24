package io.github.jaouadioussama.pixora.user.photo;

/** The square the user framed, in pixels of the upright photo, origin at the top left. */
record Crop(long x, long y, long size) {

  /** Whether the square is inside a photo of this size. Written so that no sum can overflow. */
  boolean fits(int width, int height) {
    return size >= 1
        && x >= 0
        && y >= 0
        && size <= width
        && x <= width - size
        && size <= height
        && y <= height - size;
  }
}
