package io.github.jaouadioussama.pixora.user.photo;

import io.github.jaouadioussama.pixora.user.config.ValidationFailedException;
import io.github.jaouadioussama.pixora.user.config.ValidationFailedException.FieldError;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * The {@code PhotoUploadRequest} schema of the contract, read by hand so that every bad member gets
 * its own field code. The values are what the client declares: the signed URL holds the storage to
 * them, and the content is checked when the photo is saved.
 */
record PhotoUploadRequest(String contentType, long size) {

  private static final Set<String> TYPES = Set.of("image/jpeg", "image/png", "image/webp");
  private static final BigInteger MAX_SIZE = BigInteger.valueOf(PhotoStorage.MAX_UPLOAD_BYTES);

  static PhotoUploadRequest from(JsonNode body) {
    List<FieldError> errors = new ArrayList<>();
    String contentType = contentType(body.get("contentType"), errors);
    long size = size(body.get("size"), errors);
    for (var member : body.properties()) {
      if (!member.getKey().equals("contentType") && !member.getKey().equals("size")) {
        errors.add(
            new FieldError(member.getKey(), "UNKNOWN_FIELD", "This field is not accepted here."));
      }
    }
    if (!errors.isEmpty()) {
      throw new ValidationFailedException(errors);
    }
    return new PhotoUploadRequest(contentType, size);
  }

  private static String contentType(@Nullable JsonNode value, List<FieldError> errors) {
    if (value == null || !value.isString()) {
      errors.add(new FieldError("contentType", "INVALID_TYPE", "This field must be a string."));
      return "";
    }
    String type = value.stringValue("");
    if (!TYPES.contains(type)) {
      errors.add(
          new FieldError(
              "contentType", "UNSUPPORTED_TYPE", "The photo must be a JPEG, PNG or WebP image."));
    }
    return type;
  }

  private static long size(@Nullable JsonNode value, List<FieldError> errors) {
    if (value == null || !value.isIntegralNumber() || value.bigIntegerValue().signum() <= 0) {
      errors.add(new FieldError("size", "INVALID_TYPE", "This field must be a positive integer."));
      return 0;
    }
    BigInteger size = value.bigIntegerValue();
    if (size.compareTo(MAX_SIZE) > 0) {
      errors.add(new FieldError("size", "TOO_LARGE", "The photo can be at most 10 MB."));
      return 0;
    }
    return size.longValue();
  }
}
