package net.monacraft.spellforge.fabric.update;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UpdatePackageVerifierTest {
  @TempDir Path temp;
  private final Map<String, String> environment =
      Map.of(
          "minecraft",
          "26.1.2",
          "java",
          "25",
          "fabricloader",
          "0.19.4",
          "fabric-api",
          "0.155.2+26.1.2");

  private JsonObject metadata() {
    return JsonParser.parseString(
            "{\"id\":\"monaspellforge\",\"version\":\"2.0.0-alpha.39\",\"environment\":\"client\",\"custom\":{\"monaspellforgeUpdater\":{\"schema\":1,\"protocol\":1}},\"depends\":{\"minecraft\":\"26.1.2\",\"java\":\">=25\",\"fabricloader\":\">=0.19.4\",\"fabric-api\":\"*\"}}")
        .getAsJsonObject();
  }

  private Path jar(JsonObject meta) throws Exception {
    Path file = temp.resolve(UUID.randomUUID() + ".jar");
    try (var zip = new ZipOutputStream(Files.newOutputStream(file))) {
      zip.putNextEntry(new ZipEntry("fabric.mod.json"));
      zip.write(meta.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
      zip.closeEntry();
    }
    return file;
  }

  private void verify(Path file) throws Exception {
    UpdatePackageVerifier.verify(
        file, UpdatePackageVerifier.sha256(file), "2.0.0-alpha.39", 1, environment);
  }

  @Test
  void acceptsCompatibleFabricPackageAndChecksum() throws Exception {
    verify(jar(metadata()));
  }

  @Test
  void rejectsChangedDownloadBytes() throws Exception {
    Path file = jar(metadata());
    String hash = UpdatePackageVerifier.sha256(file);
    Files.writeString(file, "changed");
    assertThrows(
        IOException.class,
        () -> UpdatePackageVerifier.verify(file, hash, "2.0.0-alpha.39", 1, environment));
  }

  @Test
  void rejectsOtherModOrReleaseVersion() throws Exception {
    var meta = metadata();
    meta.addProperty("id", "othermod");
    Path other = jar(meta);
    assertThrows(IOException.class, () -> verify(other));
    meta = metadata();
    meta.addProperty("version", "2.0.0-alpha.40");
    Path file = jar(meta);
    assertThrows(IOException.class, () -> verify(file));
  }

  @Test
  void checksMinecraftLoaderJavaAndMissingDependencies() throws Exception {
    for (String key : List.of("minecraft", "fabricloader", "java", "new-required-mod")) {
      var meta = metadata();
      meta.getAsJsonObject("depends")
          .addProperty(key, key.equals("minecraft") ? "26.1.3" : ">=999");
      Path file = jar(meta);
      assertThrows(IOException.class, () -> verify(file), key);
    }
  }

  @Test
  void rejectsNewProtocolAndUnmarkedLegacyPackage() throws Exception {
    var meta = metadata();
    meta.getAsJsonObject("custom")
        .getAsJsonObject("monaspellforgeUpdater")
        .addProperty("protocol", 2);
    Path changed = jar(meta);
    assertThrows(IOException.class, () -> verify(changed));
    meta = metadata();
    meta.remove("custom");
    Path legacy = jar(meta);
    assertThrows(IOException.class, () -> verify(legacy));
  }

  @Test
  void blocksDeclaredConflicts() throws Exception {
    var meta = metadata();
    var conflicts = new JsonObject();
    conflicts.addProperty("fabric-api", "*");
    meta.add("breaks", conflicts);
    Path file = jar(meta);
    assertThrows(IOException.class, () -> verify(file));
  }

  @Test
  void checksumSelectionRequiresExactArtifactName() throws Exception {
    String hash = "a".repeat(64);
    assertEquals(hash, UpdatePackageVerifier.checksum(hash + "  *mod.jar\n", "mod.jar"));
    assertThrows(
        IOException.class,
        () -> UpdatePackageVerifier.checksum(hash + "  different-mod.jar\n", "mod.jar"));
  }
}
