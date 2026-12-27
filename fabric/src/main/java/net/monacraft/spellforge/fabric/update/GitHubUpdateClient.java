package net.monacraft.spellforge.fabric.update;

import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;

public final class GitHubUpdateClient {
  private final HttpClient http =
      HttpClient.newBuilder()
          .connectTimeout(Duration.ofSeconds(15))
          .followRedirects(HttpClient.Redirect.NEVER)
          .build();

  public List<UpdateReleases.Release> releases(
      String current, String minecraft, boolean prereleases) throws Exception {
    URI api =
        URI.create(
            "https://api.github.com/repos/" + UpdateReleases.REPOSITORY + "/releases?per_page=30");
    try (InputStream in = get(api, true)) {
      byte[] bytes = bounded(in, 2 * 1024 * 1024);
      return UpdateReleases.select(
          JsonParser.parseString(new String(bytes, java.nio.charset.StandardCharsets.UTF_8))
              .getAsJsonArray(),
          current,
          minecraft,
          prereleases);
    }
  }

  public String download(UpdateReleases.Release release, Path destination) throws Exception {
    String sha = release.sha256();
    if (sha.isEmpty())
      try (InputStream in = get(release.checksumUrl(), false)) {
        sha =
            UpdatePackageVerifier.checksum(
                new String(bounded(in, 65536), java.nio.charset.StandardCharsets.UTF_8),
                release.name());
      }
    boolean complete = false, created = false;
    try {
      try (InputStream in = get(release.url(), false);
          OutputStream out = Files.newOutputStream(destination, StandardOpenOption.CREATE_NEW)) {
        created = true;
        byte[] buffer = new byte[16384];
        long total = 0;
        for (int count; (count = in.read(buffer)) != -1; ) {
          total += count;
          if (total > UpdateReleases.MAX_JAR || total > release.size())
            throw new IOException("更新ファイルが大きすぎます");
          out.write(buffer, 0, count);
        }
        if (total != release.size()) throw new IOException("更新ファイルの取得が途中で終了しました");
      }
      if (!sha.equals(UpdatePackageVerifier.sha256(destination)))
        throw new IOException("更新ファイルのSHA-256が一致しません");
      complete = true;
      return sha;
    } finally {
      if (created && !complete) Files.deleteIfExists(destination);
    }
  }

  private InputStream get(URI uri, boolean api) throws Exception {
    for (int redirects = 0; redirects <= 5; redirects++) {
      if (api ? !uri.getHost().equals("api.github.com") : !UpdateReleases.allowedRedirect(uri))
        throw new IOException("許可されていない更新先です");
      HttpRequest.Builder request =
          HttpRequest.newBuilder(uri)
              .timeout(Duration.ofSeconds(45))
              .header("User-Agent", "MonaSpellForge-Updater/1");
      if (api)
        request
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28");
      HttpResponse<InputStream> response =
          http.send(request.GET().build(), HttpResponse.BodyHandlers.ofInputStream());
      int code = response.statusCode();
      if (code == 200) return response.body();
      response.body().close();
      if (code == 403 || code == 429) throw new IOException("GitHubの取得制限中です。後で再確認します");
      if (!api && Set.of(301, 302, 303, 307, 308).contains(code)) {
        uri = uri.resolve(response.headers().firstValue("location").orElseThrow());
        continue;
      }
      throw new IOException("更新の取得に失敗しました（HTTP " + code + "）");
    }
    throw new IOException("更新先の転送が多すぎます");
  }

  private static byte[] bounded(InputStream in, int maximum) throws IOException {
    byte[] bytes = in.readNBytes(maximum + 1);
    if (bytes.length > maximum) throw new IOException("更新情報が大きすぎます");
    return bytes;
  }

  public void stop() {
    http.shutdownNow();
  }
}
