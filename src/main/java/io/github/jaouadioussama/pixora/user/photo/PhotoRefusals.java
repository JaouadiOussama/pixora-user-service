package io.github.jaouadioussama.pixora.user.photo;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import org.springframework.http.HttpStatus;

/** Why a photo is refused, as the problems of the contract. */
final class PhotoRefusals {

  private PhotoRefusals() {}

  static ProblemException unsupported() {
    return new ProblemException(
        HttpStatus.BAD_REQUEST, "PHOTO_UNSUPPORTED", "The file can't be used as a photo.");
  }

  static ProblemException fileMissing() {
    return new ProblemException(
        HttpStatus.BAD_REQUEST, "UPLOAD_FILE_MISSING", "No file was uploaded for this upload.");
  }

  static ProblemException fileTooLarge() {
    return new ProblemException(
        HttpStatus.BAD_REQUEST, "UPLOAD_FILE_TOO_LARGE", "The file can be at most 10 MB.");
  }

  static ProblemException cropInvalid() {
    return new ProblemException(
        HttpStatus.BAD_REQUEST, "PHOTO_CROP_INVALID", "The square doesn't fit in the photo.");
  }
}
