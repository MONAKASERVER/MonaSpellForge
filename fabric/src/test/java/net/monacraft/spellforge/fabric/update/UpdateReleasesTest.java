package net.monacraft.spellforge.fabric.update;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import java.net.URI;
import java.util.*;
import org.junit.jupiter.api.Test;

class UpdateReleasesTest {
  private JsonObject release(String version, String minecraft) {
    var r = new JsonObject();
    r.addProperty("tag_name", "v" + version);
    r.addProperty("draft", false);
    r.addProperty("prerelease", version.contains("-"));
    var a = new JsonObject();
    String name = "MonaSpellForge-Fabric-" + minecraft + "-" + version + ".jar";
    a.addProperty("name", name);
    a.addProperty(
        "browser_download_url",
        "https://github.com/MONAKASERVER/MonaSpellForge/releases/download/v"
            + version
            + "/"
            + name);
    a.addProperty("size", 1024);
    a.addProperty("state", "uploaded");
    a.addProperty("digest", "sha256:" + "a".repeat(64));
    JsonArray assets = new JsonArray();
    assets.add(a);
    r.add("assets", assets);
    return r;
  }

  @Test
  void selectsSemanticVersionsIncludingAlphaReleasesRatherThanGithubLatest() {
    var list = new JsonArray();
    for (String v :
        List.of(
            "2.0.0-alpha.38",
            "2.0.0-alpha.39",
            "2.0.0-alpha.40",
            "2.0.0",
            "2.1.0",
            "3.0.0-alpha.1")) list.add(release(v, "26.1.2"));
    assertEquals(
        List.of("2.1.0", "2.0.0", "2.0.0-alpha.40", "2.0.0-alpha.39"),
        UpdateReleases.select(list, "2.0.0-alpha.38", "26.1.2", true).stream()
            .map(UpdateReleases.Release::version)
            .toList());
    assertEquals(2, UpdateReleases.select(list, "2.0.0-alpha.38", "26.1.2", false).size());
  }

  @Test
  void skipsDraftsWrongMinecraftWrongRepositoryAndOversizedArtifacts() {
    var list = new JsonArray();
    var draft = release("2.0.0-alpha.39", "26.1.2");
    draft.addProperty("draft", true);
    list.add(draft);
    list.add(release("2.0.0-alpha.40", "26.1.3"));
    var evil = release("2.0.0-alpha.41", "26.1.2");
    evil.getAsJsonArray("assets")
        .get(0)
        .getAsJsonObject()
        .addProperty("browser_download_url", "https://github.com/other/repo/fake.jar");
    list.add(evil);
    var huge = release("2.0.0-alpha.42", "26.1.2");
    huge.getAsJsonArray("assets")
        .get(0)
        .getAsJsonObject()
        .addProperty("size", UpdateReleases.MAX_JAR + 1);
    list.add(huge);
    assertTrue(UpdateReleases.select(list, "2.0.0-alpha.38", "26.1.2", true).isEmpty());
  }

  @Test
  void missingDigestRequiresOfficialChecksumAsset() {
    var r = release("2.0.0-alpha.39", "26.1.2");
    r.getAsJsonArray("assets").get(0).getAsJsonObject().remove("digest");
    var list = new JsonArray();
    list.add(r);
    assertTrue(UpdateReleases.select(list, "2.0.0-alpha.38", "26.1.2", true).isEmpty());
    var sum = new JsonObject();
    sum.addProperty("name", "SHA256SUMS-alpha39.txt");
    sum.addProperty(
        "browser_download_url",
        "https://github.com/MONAKASERVER/MonaSpellForge/releases/download/v2.0.0-alpha.39/SHA256SUMS-alpha39.txt");
    r.getAsJsonArray("assets").add(sum);
    assertEquals(1, UpdateReleases.select(list, "2.0.0-alpha.38", "26.1.2", true).size());
  }

  @Test
  void redirectsRequireHttpsAndKnownGithubAssetHosts() {
    assertTrue(
        UpdateReleases.allowedRedirect(
            URI.create("https://release-assets.githubusercontent.com/path?token=fixture")));
    for (String value :
        List.of(
            "http://github.com/file",
            "https://github.com.evil.test/file",
            "https://user@github.com/file",
            "https://example.com/file",
            "https://github.com:8443/file"))
      assertFalse(UpdateReleases.allowedRedirect(URI.create(value)), value);
  }
}
