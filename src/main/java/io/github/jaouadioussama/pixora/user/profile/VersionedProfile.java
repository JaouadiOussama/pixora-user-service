package io.github.jaouadioussama.pixora.user.profile;

/** The signed-in user's profile with the version that becomes its {@code ETag}. */
record VersionedProfile(ProfileResponse response, long version) {

  /** The strong entity tag, which {@code If-Match} must equal to change the profile. */
  String eTag() {
    return "\"" + version + "\"";
  }
}
