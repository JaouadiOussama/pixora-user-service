package io.github.jaouadioussama.pixora.user;

import static org.awaitility.Awaitility.await;

import com.github.dockerjava.api.command.InspectContainerResponse;
import java.net.URI;
import java.util.List;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * SeaweedFS as the dev stack runs it (hub {@code compose/compose.yaml}), with both buckets. It has
 * identities because without any it accepts anonymous requests; user-service's one is limited to
 * its own prefix, as in Compose.
 */
final class SeaweedFsContainer extends GenericContainer<SeaweedFsContainer> {

  static final String SECRET_KEY = "test-only-user-service";

  private static final String ADMIN_SECRET_KEY = "test-only-admin";

  private static final String IDENTITIES =
      """
      {"identities": [
        {"name": "admin", "actions": ["Admin"],
         "credentials": [{"accessKey": "admin", "secretKey": "%s"}]},
        {"name": "user-service",
         "actions": ["Read:uploads/profiles/*", "Write:uploads/profiles/*",
                     "Read:media/profiles/*", "Write:media/profiles/*"],
         "credentials": [{"accessKey": "user-service", "secretKey": "%s"}]}
      ]}
      """
          .formatted(ADMIN_SECRET_KEY, SECRET_KEY);

  SeaweedFsContainer() {
    super(
        "chrislusf/seaweedfs:4.59@sha256:99e4fa17c0e5e449e75faa67957a6216b4c342f9c5ab868474c25d5f028c3aef");
    withCopyToContainer(Transferable.of(IDENTITIES), "/etc/seaweedfs/s3.json");
    withCommand(
        "server",
        "-dir=/data",
        "-ip=127.0.0.1",
        "-ip.bind=127.0.0.1",
        "-volume.max=32",
        // The default makes the storage read-only under 1% free, which a full dev laptop can be.
        "-volume.minFreeSpace=100MiB",
        "-master.volumeSizeLimitMB=128",
        "-s3",
        "-s3.ip.bind=0.0.0.0",
        "-s3.port=8333",
        "-s3.config=/etc/seaweedfs/s3.json",
        "-s3.iam=false",
        "-s3.port.iceberg=0",
        "-s3.port.lance=0");
    withExposedPorts(8333);
    waitingFor(Wait.forHttp("/status").forPort(8333));
  }

  URI endpoint() {
    return URI.create("http://" + getHost() + ":" + getMappedPort(8333));
  }

  @Override
  protected void containerIsStarted(InspectContainerResponse containerInfo) {
    try (S3Client admin =
        S3Client.builder()
            .endpointOverride(endpoint())
            .region(Region.US_EAST_1)
            .credentialsProvider(
                StaticCredentialsProvider.create(
                    AwsBasicCredentials.create("admin", ADMIN_SECRET_KEY)))
            .forcePathStyle(true)
            .build()) {
      List.of("uploads", "media").forEach(name -> admin.createBucket(b -> b.bucket(name)));
      // The volume server can register a moment after the S3 port answers: wait for one write.
      await()
          .ignoreExceptions()
          .until(
              () -> {
                admin.putObject(
                    b -> b.bucket("uploads").key("ready"), RequestBody.fromString("ready"));
                return true;
              });
    }
  }
}
