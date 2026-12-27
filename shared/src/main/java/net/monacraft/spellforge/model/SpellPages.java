package net.monacraft.spellforge.model;

/** Stable 4×8 normal-spell pages shared by input and presentation. */
public final class SpellPages {
  public static final int PAGES = 4, SIZE = 8, MAX = PAGES * SIZE;

  public static int size(int page, int total) {
    return page < 0 || page >= PAGES ? 0 : Math.clamp(Math.min(MAX, total) - page * SIZE, 0, SIZE);
  }

  public static int global(int page, int local, int total) {
    return local < 0 || local >= size(page, total) ? -1 : page * SIZE + local;
  }

  private SpellPages() {}
}
