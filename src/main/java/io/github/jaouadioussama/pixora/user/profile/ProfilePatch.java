package io.github.jaouadioussama.pixora.user.profile;

import io.github.jaouadioussama.pixora.user.config.ValidationFailedException.FieldError;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * The {@code CurrentUserPatch} schema of the contract, read by hand: a merge patch (RFC 7396) tells
 * an absent member from a {@code null} one, and every bad member gets its own field error.
 *
 * @param setsDisplayName whether the patch changes the display name, to a value or to none
 * @param displayName the cleaned value to store
 * @param errors the unknown members and the values of the wrong type
 */
record ProfilePatch(
    boolean setsDisplayName,
    @UserTextLimit(max = 50, lines = UserText.Lines.SINGLE) @Nullable String displayName,
    boolean setsBio,
    @UserTextLimit(max = 150, lines = UserText.Lines.MULTI) @Nullable String bio,
    List<FieldError> errors) {

  static ProfilePatch from(JsonNode body) {
    boolean setsDisplayName = false;
    boolean setsBio = false;
    @Nullable String displayName = null;
    @Nullable String bio = null;
    List<FieldError> errors = new ArrayList<>();
    for (var member : body.properties()) {
      String name = member.getKey();
      JsonNode value = member.getValue();
      if (!name.equals("displayName") && !name.equals("bio")) {
        errors.add(new FieldError(name, "UNKNOWN_FIELD", "This field can't be changed here."));
      } else if (!value.isNull() && !value.isString()) {
        errors.add(new FieldError(name, "INVALID_TYPE", "This field must be a string or null."));
      } else if (name.equals("displayName")) {
        setsDisplayName = true;
        displayName = UserText.clean(value.stringValue(null), UserText.Lines.SINGLE);
      } else {
        setsBio = true;
        bio = UserText.clean(value.stringValue(null), UserText.Lines.MULTI);
      }
    }
    return new ProfilePatch(setsDisplayName, displayName, setsBio, bio, List.copyOf(errors));
  }
}
