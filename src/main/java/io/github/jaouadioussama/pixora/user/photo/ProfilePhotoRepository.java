package io.github.jaouadioussama.pixora.user.photo;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.repository.Repository;

interface ProfilePhotoRepository extends Repository<ProfilePhoto, UUID> {

  ProfilePhoto save(ProfilePhoto photo);

  /** The user's uploads requested after this moment, the newest first. */
  List<ProfilePhoto> findByProfileIdAndCreatedAtAfterOrderByCreatedAtDesc(
      UUID profileId, Instant after, Limit limit);
}
