package net.monacraft.spellforge.fabric.update;

import com.google.gson.*;
import java.net.URI;
import java.util.*;
import net.fabricmc.loader.api.Version;

/** Only releases and assets from MONAKASERVER/MonaSpellForge are eligible. */
public final class UpdateReleases {
  public static final String REPOSITORY = "MONAKASERVER/MonaSpellForge";
  public static final long MAX_JAR = 32L * 1024 * 1024;

  public record Release(
      String version,
      String tag,
      String name,
      URI url,
      long size,
      String sha256,
      URI checksumUrl) {}

  public static List<Release> select(
      JsonArray releases, String current, String minecraft, boolean prereleases) {
    List<Release> result = new ArrayList<>();
    for (JsonElement element : releases)
      try {
        JsonObject r = element.getAsJsonObject();
        if (flag(r, "draft")) continue;
        String tag = r.get("tag_name").getAsString(),
            version = tag.startsWith("v") ? tag.substring(1) : tag;
        if (!version.matches("[0-9]+\\.[0-9]+\\.[0-9]+(?:-(?:alpha|beta|rc)\\.[0-9]+)?")) continue;
        if (!prereleases && (flag(r, "prerelease") || version.contains("-"))) continue;
        if (!version.split("\\.")[0].equals(current.split("\\.")[0])
            || compare(version, current) <= 0) continue;
        String wanted = "MonaSpellForge-Fabric-" + minecraft + "-" + version + ".jar";
        JsonObject jar = null;
        URI checksums = null;
        for (JsonElement asset : r.getAsJsonArray("assets")) {
          JsonObject a = asset.getAsJsonObject();
          String name = a.get("name").getAsString();
          if (a.has("state") && !a.get("state").getAsString().equals("uploaded")) continue;
          if (name.equals(wanted)) jar = a;
          if (name.matches("SHA256SUMS(?:-[A-Za-z0-9._-]+)?\\.txt")) {
            URI u = URI.create(a.get("browser_download_url").getAsString());
            if (officialAsset(u, tag, name)) checksums = u;
          }
        }
        if (jar == null) continue;
        URI url = URI.create(jar.get("browser_download_url").getAsString());
        long size = jar.get("size").getAsLong();
        String digest =
            jar.has("digest") && !jar.get("digest").isJsonNull()
                ? jar.get("digest").getAsString()
                : "";
        String sha =
            digest.matches("sha256:[a-fA-F0-9]{64}")
                ? digest.substring(7).toLowerCase(Locale.ROOT)
                : "";
        if (!officialAsset(url, tag, wanted)
            || size <= 0
            || size > MAX_JAR
            || sha.isEmpty() && checksums == null) continue;
        result.add(new Release(version, tag, wanted, url, size, sha, checksums));
      } catch (RuntimeException ignored) {
      }
    result.sort((a, b) -> compare(b.version(), a.version()));
    return List.copyOf(result);
  }

  public static boolean officialAsset(URI uri, String tag, String name) {
    return secure(uri)
        && uri.getHost().equalsIgnoreCase("github.com")
        && uri.getRawQuery() == null
        && uri.getPath().equals("/" + REPOSITORY + "/releases/download/" + tag + "/" + name);
  }

  public static boolean allowedRedirect(URI uri) {
    return secure(uri)
        && Set.of(
                "github.com",
                "release-assets.githubusercontent.com",
                "objects.githubusercontent.com")
            .contains(uri.getHost().toLowerCase(Locale.ROOT));
  }

  private static boolean secure(URI uri) {
    return uri.getScheme() != null
        && uri.getScheme().equalsIgnoreCase("https")
        && uri.getHost() != null
        && uri.getUserInfo() == null
        && (uri.getPort() == -1 || uri.getPort() == 443)
        && uri.getFragment() == null;
  }

  private static boolean flag(JsonObject o, String name) {
    return o.has(name) && o.get(name).getAsBoolean();
  }

  private static int compare(String a, String b) {
    try {
      return Version.parse(a).compareTo(Version.parse(b));
    } catch (Exception error) {
      return 0;
    }
  }

  private UpdateReleases() {}
}
