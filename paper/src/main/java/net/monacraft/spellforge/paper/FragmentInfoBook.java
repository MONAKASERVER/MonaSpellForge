package net.monacraft.spellforge.paper;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.monacraft.spellforge.catalog.*;
import net.monacraft.spellforge.model.SpellModel.FragmentDefinition;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;

final class FragmentInfoBook {
  static void open(Player player, FragmentDefinition definition, int level) {
    var book = new ItemStack(Material.WRITTEN_BOOK);
    var meta = (BookMeta) book.getItemMeta();
    meta.setTitle("魔術欠片の詳細");
    meta.setAuthor("MONAKA SERVER");
    var rows = new ArrayList<String>();
    rows.addAll(FragmentDetails.wrap(FragmentPresentation.get(definition.id()).plainName(), 18));
    rows.addAll(FragmentDetails.wrap(definition.id(), 18));
    for (String line : FragmentDetails.lines(definition, level, true)) {
      rows.add("");
      rows.addAll(FragmentDetails.wrap(line, 18));
    }
    var pages = new ArrayList<Component>();
    for (int i = 0; i < rows.size(); i += 12)
      pages.add(Component.text(String.join("\n", rows.subList(i, Math.min(rows.size(), i + 12)))));
    meta.pages(pages);
    book.setItemMeta(meta);
    player.openBook(book);
  }

  private FragmentInfoBook() {}
}
