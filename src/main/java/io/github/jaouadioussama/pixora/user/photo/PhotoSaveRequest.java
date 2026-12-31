package io.github.jaouadioussama.pixora.user.photo;

import io.github.jaouadioussama.pixora.user.config.ValidationFailedException;
import io.github.jaouadioussama.pixora.user.config.ValidationFailedException.FieldError;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * The {@code PhotoSaveRequest} schema of the contract, read by hand so that every bad member gets
 * its own field code. Whether the square fits is only known once the file is read.
 */
record PhotoSaveRequest(UUID uploadId, Crop crop) {

  /** {@code UUID.fromString} also takes shortened forms. */
  private static final Pattern UUID_FORM =
      Pattern.compile("\\p{XDigit}{8}(-\\p{XDigit}{4}){3}-\\p{XDigit}{12}");

  private static final BigInteger MIN_LONG = BigInteger.valueOf(Long.MIN_VALUE);
  private static final BigInteger MAX_LONG = BigInteger.valueOf(Long.MAX_VALUE);

  static PhotoSaveRequest from(JsonNode body) {
    List<FieldError> errors = new ArrayList<>();
    UUID uploadId = uploadId(body.get("uploadId"), errors);
    Crop crop = crop(body.get("crop"), errors);
    refuseOtherMembers(body, "", Set.of("uploadId", "crop"), errors);
    if (!errors.isEmpty()) {
      throw new ValidationFailedException(errors);
    }
    return new PhotoSaveRequest(uploadId, crop);
  }

  private static UUID uploadId(@Nullable JsonNode value, List<FieldError> errors) {
    if (value == null || !value.isString() || !UUID_FORM.matcher(value.stringValue("")).matches()) {
      errors.add(new FieldError("uploadId", "INVALID_TYPE", "This field must be a UUID."));
      return new UUID(0, 0);
    }
    return UUID.fromString(value.stringValue(""));
  }

  private static Crop crop(@Nullable JsonNode value, List<FieldError> errors) {
    if (value == null || !value.isObject()) {
      errors.add(new FieldError("crop", "INVALID_TYPE", "This field must be an object."));
      return new Crop(0, 0, 0);
    }
    Crop crop =
        new Crop(
            integer(value, "x", errors),
            integer(value, "y", errors),
            integer(value, "size", errors));
    refuseOtherMembers(value, "crop.", Set.of("x", "y", "size"), errors);
    return crop;
  }

  /**
   * An integer too large for a {@code long} becomes the nearest one: it is just as far outside
   * every photo.
   */
  private static long integer(JsonNode crop, String name, List<FieldError> errors) {
    JsonNode value = crop.get(name);
    if (value == null || !value.isIntegralNumber()) {
      errors.add(new FieldError("crop." + name, "INVALID_TYPE", "This field must be an integer."));
      return 0;
    }
    return value.bigIntegerValue().max(MIN_LONG).min(MAX_LONG).longValue();
  }

  private static void refuseOtherMembers(
      JsonNode object, String path, Set<String> accepted, List<FieldError> errors) {
    for (var member : object.properties()) {
      if (!accepted.contains(member.getKey())) {
        errors.add(
            new FieldError(
                path + member.getKey(), "UNKNOWN_FIELD", "This field is not accepted here."));
      }
    }
  }
}
