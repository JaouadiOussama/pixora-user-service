package io.github.jaouadioussama.pixora.user.photo;

import java.net.URI;
import java.util.UUID;

/**
 * The {@code PhotoUpload} schema of the contract.
 *
 * @param url lets its holder upload the file, so it stays out of logs
 */
record PhotoUpload(UUID uploadId, URI url) {

  /** A record would print the URL, and Spring MVC prints response bodies when debugging. */
  @Override
  public String toString() {
    return "PhotoUpload[uploadId=" + uploadId + "]";
  }
}
