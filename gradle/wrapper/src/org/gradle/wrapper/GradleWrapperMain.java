package org.gradle.wrapper;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Small auditable, self-contained Gradle bootstrapper.
 * This is NOT the official Gradle wrapper jar. You can regenerate the official
 * wrapper after your first successful build with `gradle wrapper --gradle-version 8.11.1`.
 */
public final class GradleWrapperMain {
    private GradleWrapperMain() { }

    public static void main(String[] args) throws Exception {
        Path project = Path.of(System.getProperty("monkey.projectDir", ".")).toAbsolutePath().normalize();
        Path propsPath = project.resolve("gradle/wrapper/gradle-wrapper.properties");
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(propsPath)) { props.load(in); }
        String distribution = props.getProperty("distributionUrl");
        if (distribution == null || !distribution.startsWith("https://services.gradle.org/distributions/gradle-")) {
            throw new IOException("Unexpected Gradle distributionUrl: " + distribution);
        }
        String version = distribution.substring(distribution.lastIndexOf('/') + 1).replace("-bin.zip", "").replace("-all.zip", "");
        String gradleHomeEnv = System.getenv("GRADLE_USER_HOME");
        Path cacheRoot = (gradleHomeEnv != null && !gradleHomeEnv.isBlank())
            ? Path.of(gradleHomeEnv) : Path.of(System.getProperty("user.home"), ".gradle");
        Path destination = cacheRoot.resolve("wrapper/dists/" + version + "-monkey");
        Path installDir = destination.resolve(version);
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        Path gradle = installDir.resolve(windows ? "bin/gradle.bat" : "bin/gradle");
        Files.createDirectories(destination);
        try (FileChannel channel = FileChannel.open(destination.resolve(".lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock lock = channel.lock()) {
            if (!Files.isRegularFile(gradle)) {
                Path zip = destination.resolve("download.zip.part");
                System.out.println("Downloading " + distribution);
                HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
                    .connectTimeout(Duration.ofSeconds(30)).build();
                HttpRequest request = HttpRequest.newBuilder(URI.create(distribution))
                    .timeout(Duration.ofMinutes(10)).GET().build();
                HttpResponse<Path> response = client.send(request, HttpResponse.BodyHandlers.ofFile(zip));
                if (response.statusCode() != 200) {
                    Files.deleteIfExists(zip);
                    throw new IOException("Gradle download returned HTTP " + response.statusCode());
                }
                try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(zip))) {
                    ZipEntry entry;
                    while ((entry = zis.getNextEntry()) != null) {
                        Path target = destination.resolve(entry.getName()).normalize();
                        if (!target.startsWith(destination)) throw new IOException("Invalid ZIP entry: " + entry.getName());
                        if (entry.isDirectory()) Files.createDirectories(target);
                        else {
                            Files.createDirectories(target.getParent());
                            Files.copy(zis, target, StandardCopyOption.REPLACE_EXISTING);
                        }
                        zis.closeEntry();
                    }
                } finally { Files.deleteIfExists(zip); }
                if (!Files.isRegularFile(gradle)) throw new IOException("Gradle archive missing " + gradle);
                if (!windows) gradle.toFile().setExecutable(true);
            }
        }
        List<String> cmd = new ArrayList<>();
        cmd.add(gradle.toString());
        cmd.addAll(Arrays.asList(args));
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(Path.of("").toAbsolutePath().toFile()).inheritIO();
        int exitCode = pb.start().waitFor();
        System.exit(exitCode);
    }
}
