package net.monacraft.spellforge.fabric.update;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.ZipFile;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;

public final class UpdatePackageVerifier {
  public static void verify(
      Path jar,
      String expectedSha,
      String expectedVersion,
      int protocol,
      Map<String, String> installed)
      throws Exception {
    if (!expectedSha.matches("[a-f0-9]{64}") || !sha256(jar).equals(expectedSha))
      throw new IOException("SHA-256が一致しません");
    try (ZipFile zip = new ZipFile(jar.toFile())) {
      var entry = zip.getEntry("fabric.mod.json");
      if (entry == null) throw new IOException("Fabric Modではありません");
      byte[] bytes;
      try (InputStream in = zip.getInputStream(entry)) {
        bytes = in.readNBytes(65537);
      }
      if (bytes.length > 65536) throw new IOException("Mod情報が大きすぎます");
      JsonObject metadata =
          JsonParser.parseString(new String(bytes, java.nio.charset.StandardCharsets.UTF_8))
              .getAsJsonObject();
      if (!"monaspellforge".equals(metadata.get("id").getAsString())
          || !expectedVersion.equals(metadata.get("version").getAsString()))
        throw new IOException("Modの種類または版が一致しません");
      JsonObject updater =
          metadata.getAsJsonObject("custom").getAsJsonObject("monaspellforgeUpdater");
      if (updater.get("schema").getAsInt() != 1 || updater.get("protocol").getAsInt() != protocol)
        throw new IOException("更新方式または通信形式が異なります");
      if (metadata.has("environment")
          && !Set.of("client", "*").contains(metadata.get("environment").getAsString()))
        throw new IOException("クライアント用Modではありません");
      for (var dependency : metadata.getAsJsonObject("depends").entrySet()) {
        String actual = installed.get(dependency.getKey());
        if (actual == null || !matches(dependency.getValue(), actual))
          throw new IOException("必要な環境を満たしません: " + dependency.getKey());
      }
      if (metadata.has("breaks"))
        for (var broken : metadata.getAsJsonObject("breaks").entrySet()) {
          String actual = installed.get(broken.getKey());
          if (actual != null && matches(broken.getValue(), actual))
            throw new IOException("競合するModがあります: " + broken.getKey());
        }
    } catch (NullPointerException | IllegalStateException malformed) {
      throw new IOException("更新用Mod情報がありません", malformed);
    }
  }

  private static boolean matches(JsonElement constraint, String actual) {
    if (constraint.isJsonArray()) {
      for (var value : constraint.getAsJsonArray()) if (matches(value, actual)) return true;
      return false;
    }
    try {
      return VersionPredicate.parse(constraint.getAsString()).test(Version.parse(actual));
    } catch (Exception ignored) {
      return false;
    }
  }

  public static String sha256(Path path) throws Exception {
    var digest = MessageDigest.getInstance("SHA-256");
    try (InputStream input = Files.newInputStream(path)) {
      byte[] buffer = new byte[16384];
      for (int n; (n = input.read(buffer)) != -1; ) digest.update(buffer, 0, n);
    }
    return HexFormat.of().formatHex(digest.digest());
  }

  public static String checksum(String text, String filename) throws IOException {
    for (String line : text.lines().toList()) {
      String[] fields = line.strip().split("\\s+", 2);
      if (fields.length == 2
          && fields[0].matches("[a-fA-F0-9]{64}")
          && fields[1].replaceFirst("^\\*", "").equals(filename))
        return fields[0].toLowerCase(Locale.ROOT);
    }
    throw new IOException("配布ファイルのSHA-256が見つかりません");
  }

  private UpdatePackageVerifier() {}
}
