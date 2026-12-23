package io.github.jaouadioussama.pixora.user.profile;

/** The signed-in user's profile with the version that becomes its {@code ETag}. */
public record VersionedProfile(ProfileResponse response, long version) {

  /**
   * The strong entity tag, which {@code If-Match} must equal to change the profile. It names the
   * profile as well as the version: users share version numbers, and one user's tag must not let a
   * save through on another's profile.
   */
  public String eTag() {
    return "\"" + response.id() + "-" + version + "\"";
  }
}
