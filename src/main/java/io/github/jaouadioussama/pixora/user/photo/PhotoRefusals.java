package io.github.jaouadioussama.pixora.user.photo;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import java.net.URI;
import java.util.Locale;
import org.springframework.http.HttpStatus;

/** Why a photo is refused, as the problems of the contract. */
final class PhotoRefusals {

  private static final String CATALOG =
      "https://github.com/JaouadiOussama/pixora/blob/main/contracts/problem-types.md#";

  private PhotoRefusals() {}

  static ProblemException unsupported() {
    return catalogued(
        HttpStatus.BAD_REQUEST,
        "PHOTO_UNSUPPORTED",
        "Unsupported photo",
        "The file can't be used as a photo.");
  }

  static ProblemException uploadNotFound() {
    return catalogued(
        HttpStatus.NOT_FOUND,
        "UPLOAD_NOT_FOUND",
        "Upload not found",
        "You have no upload with this id.");
  }

  static ProblemException uploadExpired() {
    return catalogued(
        HttpStatus.CONFLICT,
        "UPLOAD_EXPIRED",
        "Upload expired",
        "This upload expired or was already used.");
  }

  /** The storage failed, not the request. */
  static ProblemException notSaved() {
    return new ProblemException(
        HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE", "The photo could not be saved.");
  }

  static ProblemException fileMissing() {
    return catalogued(
        HttpStatus.BAD_REQUEST,
        "UPLOAD_FILE_MISSING",
        "No file uploaded",
        "No file was uploaded for this upload.");
  }

  static ProblemException fileTooLarge() {
    return catalogued(
        HttpStatus.BAD_REQUEST,
        "UPLOAD_FILE_TOO_LARGE",
        "File too large",
        "The file can be at most 10 MB.");
  }

  static ProblemException cropInvalid() {
    return catalogued(
        HttpStatus.BAD_REQUEST,
        "PHOTO_CROP_INVALID",
        "Invalid crop",
        "The square doesn't fit in the photo.");
  }

  /** A problem with its own entry in the hub's problem catalog, anchored after its code. */
  private static ProblemException catalogued(
      HttpStatus status, String code, String title, String detail) {
    String anchor = code.toLowerCase(Locale.ROOT).replace('_', '-');
    return new ProblemException(status, code, detail, URI.create(CATALOG + anchor), title);
  }
}
