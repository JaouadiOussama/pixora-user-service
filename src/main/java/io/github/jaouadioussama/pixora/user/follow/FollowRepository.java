package io.github.jaouadioussama.pixora.user.follow;

import io.github.jaouadioussama.pixora.user.profile.FollowLookup;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

interface FollowRepository extends Repository<Follow, FollowId> {

  /**
   * Counts the rows on each read, so no stored counter can drift from them. One statement, so the
   * three answers agree with each other.
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT
            EXISTS (SELECT 1 FROM follow WHERE follower_id = :caller AND followed_id = :profile),
            (SELECT count(*) FROM follow WHERE followed_id = :profile),
            (SELECT count(*) FROM follow WHERE follower_id = :profile)
          """)
  FollowLookup.Facts facts(@Param("caller") UUID caller, @Param("profile") UUID profile);

  /**
   * The people who follow {@code owner}, the newest follow first, from the one after the given
   * position. The row comparison lets the index start at that position, however deep the page is.
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT created_at, follower_id
          FROM follow
          WHERE followed_id = :owner AND (created_at, follower_id) < (:createdAt, :userId)
          ORDER BY created_at DESC, follower_id DESC
          LIMIT :count
          """)
  List<FollowCursor> followers(
      @Param("owner") UUID owner,
      @Param("createdAt") Instant createdAt,
      @Param("userId") UUID userId,
      @Param("count") int count);

  /** The same for the people {@code owner} follows. */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT created_at, followed_id
          FROM follow
          WHERE follower_id = :owner AND (created_at, followed_id) < (:createdAt, :userId)
          ORDER BY created_at DESC, followed_id DESC
          LIMIT :count
          """)
  List<FollowCursor> following(
      @Param("owner") UUID owner,
      @Param("createdAt") Instant createdAt,
      @Param("userId") UUID userId,
      @Param("count") int count);

  /**
   * Stores the follow unless it is there already, in one statement, so parallel calls store one row
   * and the first {@code created_at} stays.
   */
  @Transactional
  @Modifying
  @Query(
      nativeQuery = true,
      value =
          """
          INSERT INTO follow (follower_id, followed_id, created_at)
          VALUES (:follower, :followed, now())
          ON CONFLICT (follower_id, followed_id) DO NOTHING
          """)
  void insertIfAbsent(@Param("follower") UUID follower, @Param("followed") UUID followed);

  @Transactional
  @Modifying
  @Query("DELETE FROM Follow f WHERE f.id.followerId = :follower AND f.id.followedId = :followed")
  void delete(@Param("follower") UUID follower, @Param("followed") UUID followed);
}
