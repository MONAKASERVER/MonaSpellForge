package net.monacraft.spellforge.desktop;

import java.io.*;
import java.nio.charset.StandardCharsets;

/** Bounded UTF-8 newline framing; never allocate an unbounded readLine buffer. */
public final class DesktopWire {
  public static String read(InputStream input) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    int b;
    while ((b = input.read()) != -1) {
      if (b == 10) return bytes.toString(StandardCharsets.UTF_8);
      if (bytes.size() >= DesktopProtocol.MAX_LINE_BYTES)
        throw new IOException("Desktop packet too large");
      bytes.write(b);
    }
    if (bytes.size() != 0) throw new EOFException("Truncated packet");
    return null;
  }

  public static void write(OutputStream out, String json) throws IOException {
    byte[] b = json.getBytes(StandardCharsets.UTF_8);
    if (b.length > DesktopProtocol.MAX_LINE_BYTES)
      throw new IOException("Desktop packet too large");
    out.write(b);
    out.write(10);
    out.flush();
  }

  private DesktopWire() {}
}
