package net.monacraft.spellforge.paper;

import com.google.gson.*;
import java.util.*;
import net.monacraft.spellforge.api.CircuitService;
import net.monacraft.spellforge.catalog.StarterCircuitTemplates;
import net.monacraft.spellforge.compiler.CompressionRules;
import net.monacraft.spellforge.model.SpellModel.*;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/** Server-authoritative workshop: bodies and identities are always resolved on the server. */
final class WorkshopService implements AutoCloseable {
  private final FragmentMarket market;
  private final CustomFragmentService custom;
  private final CircuitService circuits;

  WorkshopService(Plugin plugin, CustomFragmentService custom, CircuitService circuits)
      throws Exception {
    this.custom = custom;
    this.circuits = circuits;
    market =
        new FragmentMarket(
            plugin.getDataFolder().toPath().resolve("fragment-market.sqlite"),
            new FragmentMarket.Money() {
              private net.milkbowl.vault.economy.Economy provider() {
                var r =
                    Bukkit.getServicesManager()
                        .getRegistration(net.milkbowl.vault.economy.Economy.class);
                return r == null ? null : r.getProvider();
              }

              public boolean available() {
                return provider() != null;
              }

              public boolean withdraw(UUID id, long cents) {
                var e = provider();
                if (e == null) throw new IllegalStateException("経済サービス停止中");
                return e.withdrawPlayer(Bukkit.getOfflinePlayer(id), cents / 100.0)
                    .transactionSuccess();
              }

              public boolean deposit(UUID id, long cents) {
                var e = provider();
                if (e == null) throw new IllegalStateException("経済サービス停止中");
                return e.depositPlayer(Bukkit.getOfflinePlayer(id), cents / 100.0)
                    .transactionSuccess();
              }
            },
            new FragmentMarket.Goods() {
              public UUID author(UUID id, int revision) {
                var t = custom.get(id, revision);
                return t == null ? null : t.author();
              }

              public boolean sellable(UUID id, int revision) {
                var t = custom.get(id, revision);
                return custom.saleReason(t).isBlank();
              }

              public void grant(UUID owner, UUID id, int revision, UUID token) {
                custom.grantVirtual(owner, id, revision, token);
              }
            });
  }

  Circuit template(Player p, String id, List<OwnedFragment> owned) {
    var recipe =
        StarterCircuitTemplates.ALL.stream()
            .filter(r -> r.id().equals(id))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("テンプレートがありません"));
    var available = new ArrayList<>(owned);
    var chosen = new ArrayList<OwnedFragment>();
    for (String kind : recipe.fragments()) {
      var f =
          available.stream()
              .filter(x -> x.fragmentId().equals(kind))
              .min(java.util.Comparator.comparingInt(OwnedFragment::level))
              .orElse(null);
      if (f == null && p.isOp())
        f =
            new OwnedFragment(
                UUID.nameUUIDFromBytes(
                    (kind + ":op").getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                kind,
                1);
      if (f == null) throw new IllegalArgumentException("必要な欠片がありません: " + kind);
      chosen.add(f);
      available.remove(f);
    }
    return StarterCircuitTemplates.create(recipe, p.getUniqueId(), chosen);
  }

  String action(Player p, UUID request, JsonObject q) {
    String action = text(q, "action");
    UUID owner = p.getUniqueId();
    switch (action) {
      case "compress", "revise" -> {
        Circuit c =
            circuits
                .getCircuit(uuid(q, "id"))
                .filter(x -> x.ownerId().equals(owner))
                .orElseThrow(() -> new IllegalArgumentException("自分の保存済み回路を選んでください"));
        if (c.revision() != q.get("revision").getAsLong())
          throw new IllegalArgumentException("回路が更新されています。一覧を更新してください");
        String name = limited(q, "name", 48), description = limited(q, "description", 160);
        if (name.isBlank()) throw new IllegalArgumentException("欠片名を入力してください");
        var t =
            action.equals("revise")
                ? custom.reviseCompressed(
                    p,
                    uuid(q, "target"),
                    q.get("headRevision").getAsInt(),
                    c,
                    name,
                    description,
                    request)
                : custom.compress(p, c, name, description, request);
        return "保存しました: " + t.name() + " v" + t.revision() + "（旧版は維持・新版は保管庫へ格納）";
      }
      case "archive", "restore" -> {
        custom.visibility(owner, uuid(q, "id"), action.equals("archive"));
        return action.equals("archive") ? "一覧から非表示にしました。発動・配布済み欠片・出品には影響しません" : "一覧に戻しました";
      }
      case "list" -> {
        market.list(
            request,
            owner,
            uuid(q, "id"),
            q.get("revision").getAsInt(),
            FragmentMarket.price(text(q, "price")),
            q.has("stock") ? FragmentMarket.stock(text(q, "stock")) : -1);
        return "出品しました。売上は受取ボタンからMONAへ戻せます";
      }
      case "stock" -> {
        market.stock(request, uuid(q, "id"), owner, FragmentMarket.stock(text(q, "stock")));
        return "在庫を更新しました";
      }
      case "cancel" -> {
        market.cancel(uuid(q, "id"), owner);
        return "出品を取り下げました";
      }
      case "buy" -> {
        var o = market.buy(request, owner, uuid(q, "id"), q.get("cents").getAsLong());
        return "購入: " + state(o.state());
      }
      case "withdraw" -> {
        var o = market.withdraw(request, owner);
        return "売上受取: " + state(o.state());
      }
      default -> throw new IllegalArgumentException("未対応の操作です");
    }
  }

  Circuit purchaseCircuit(Player p, JsonObject q) {
    market.recover(p.getUniqueId());
    var order = market.order(uuid(q, "id"));
    if (order == null
        || !order.buyer().equals(p.getUniqueId())
        || !order.state().equals("COMPLETE"))
      throw new IllegalArgumentException("配送完了した自分の購入品を選んでください。再購入は不要です");
    return custom.purchasePlacement(p.getUniqueId(), order.id(), circuits);
  }

  JsonObject snapshot(Player p, int requestedPage, String message) {
    return snapshot(p, requestedPage, message, new JsonObject());
  }

  JsonObject snapshot(Player p, int requestedPage, String message, JsonObject query) {
    int page = Math.clamp(requestedPage, 0, 100000);
    UUID owner = p.getUniqueId();
    int view = query.has("view") ? Math.clamp(query.get("view").getAsInt(), 0, 5) : -1;
    if (text(query, "action").equals("revise") && message.startsWith("保存しました:")) {
      view = 2;
      page = 0;
    }
    if (text(query, "action").equals("buy")) {
      view = 5;
      page = 0;
    }
    try {
      custom.recoverCompressions(owner);
      market.recover(owner);
    } catch (RuntimeException pending) {
      if (message.isBlank()) message = "保管庫に空きを作って更新すると未配送の欠片を再取得できます";
    }
    JsonObject data = new JsonObject();
    data.addProperty("page", page);
    data.addProperty("view", view);
    data.addProperty("message", message);
    data.addProperty("proceeds", FragmentMarket.amount(market.balance(owner)));
    JsonArray recipes = new JsonArray();
    for (var r : StarterCircuitTemplates.ALL) {
      JsonObject x = new JsonObject();
      x.addProperty("id", r.id());
      x.addProperty("name", r.name());
      x.addProperty("description", r.description());
      x.addProperty("needs", String.join(" / ", r.fragments()));
      recipes.add(x);
    }
    data.add("recipes", recipes);
    JsonArray sources = new JsonArray();
    for (var c :
        (view == -1 || view == 1
            ? circuits.getCircuits(owner).stream().skip((long) page * 8).limit(8).toList()
            : List.<Circuit>of())) {
      JsonObject x = new JsonObject();
      x.addProperty("id", c.circuitId().toString());
      x.addProperty("name", c.name());
      x.addProperty("revision", c.revision());
      x.addProperty("nodes", c.nodes().size());
      String error = "";
      try {
        CompressionRules.requireBody(c);
        var valid =
            circuits instanceof DefaultCircuitService d
                ? d.validate(c, p.isOp())
                : circuits.validate(c);
        if (!valid.valid()) error = "回路を検証・修正してください";
        else {
          x.addProperty("mana", valid.spell().manaCost());
          x.addProperty("compressedMana", CompressionRules.discounted(valid.spell().manaCost()));
        }
      } catch (RuntimeException failure) {
        error = failure.getMessage();
      }
      x.addProperty("error", Objects.toString(error, "圧縮できません"));
      sources.add(x);
    }
    data.add("circuits", sources);
    JsonArray templates = new JsonArray();
    boolean hidden = query.has("hidden") && query.get("hidden").getAsBoolean();
    String project = text(query, "project"), search = text(query, "search");
    if (search.length() > 48) search = search.substring(0, 48);
    var managed =
        view != -1 && view != 2
            ? List.<CustomFragmentService.Template>of()
            : project.isBlank()
                ? custom.managed(owner, page, hidden, search)
                : custom.history(owner, UUID.fromString(project), page);
    data.addProperty("management", true);
    data.addProperty("marketStock", true);
    data.addProperty("templateHasNext", managed.size() > 8);
    data.addProperty("project", project);
    data.addProperty("hidden", hidden);
    for (var t : managed.stream().limit(8).toList()) {
      JsonObject x = metadata(t);
      x.addProperty("sellable", custom.saleReason(t).isBlank());
      x.addProperty("saleReason", custom.saleReason(t));
      x.addProperty("owned", custom.ownedCount(owner, t.id(), t.revision()));
      x.addProperty("stored", custom.storedCount(owner, t.id(), t.revision()));
      var listing = market.active(t.id(), t.revision());
      x.addProperty("listingId", listing == null ? "" : listing.id().toString());
      x.addProperty("listingStock", listing == null ? -1 : listing.stock());
      x.addProperty("listingPrice", listing == null ? "" : FragmentMarket.amount(listing.cents()));
      x.addProperty("source", t.body().circuitId().toString());
      x.addProperty("sourceRevision", t.body().revision());
      x.addProperty("updated", t.body().updatedAt().toEpochMilli());
      templates.add(x);
    }
    data.add("templates", templates);
    JsonArray listings = new JsonArray();
    for (var l :
        view == -1 || view == 3 ? market.listings(page) : List.<FragmentMarket.Listing>of()) {
      var t = custom.get(l.template(), l.revision());
      if (t == null) continue;
      JsonObject x = metadata(t);
      x.addProperty("id", l.id().toString());
      x.addProperty("stock", l.stock());
      x.addProperty("cents", l.cents());
      x.addProperty("price", FragmentMarket.amount(l.cents()));
      x.addProperty("mine", l.seller().equals(owner));
      listings.add(x);
    }
    data.add("listings", listings);
    JsonArray orders = new JsonArray();
    for (var o : view == -1 || view == 4 ? market.orders(owner) : List.<FragmentMarket.Order>of()) {
      JsonObject x = new JsonObject();
      x.addProperty("id", o.id().toString());
      x.addProperty("state", state(o.state()));
      orders.add(x);
    }
    for (var payout :
        view == -1 || view == 4 ? market.payouts(owner) : List.<FragmentMarket.Payout>of()) {
      JsonObject x = new JsonObject();
      x.addProperty("id", payout.id().toString());
      x.addProperty(
          "state",
          "売上受取 " + FragmentMarket.amount(payout.cents()) + " MONA: " + state(payout.state()));
      orders.add(x);
    }
    data.add("orders", orders);
    var purchases = view == 5 ? market.purchases(owner, page) : List.<FragmentMarket.Order>of();
    data.addProperty("purchaseHasNext", purchases.size() > 8);
    var bought = new JsonArray();
    for (var order : purchases.stream().limit(8).toList()) {
      var t = custom.get(order.template(), order.revision());
      if (t == null) continue;
      var item = metadata(t);
      item.addProperty("id", order.id().toString());
      item.addProperty("state", state(order.state()));
      item.addProperty("ready", order.state().equals("COMPLETE"));
      item.addProperty("price", FragmentMarket.amount(order.cents()));
      item.addProperty(
          "location",
          order.state().equals("COMPLETE")
              ? custom.purchaseLocation(owner, order.id(), circuits)
              : "再購入せず状態を更新してください");
      bought.add(item);
    }
    data.add("purchases", bought);
    return data;
  }

  private JsonObject metadata(CustomFragmentService.Template t) {
    JsonObject x = new JsonObject();
    x.addProperty("id", t.id().toString());
    x.addProperty("revision", t.revision());
    x.addProperty("name", t.name());
    x.addProperty("description", t.description());
    String name = Bukkit.getOfflinePlayer(t.author()).getName();
    x.addProperty("author", name == null ? t.author().toString() : name);
    x.addProperty("nodes", t.body().nodes().size());
    double cost = custom.originalMana(t);
    x.addProperty("mana", cost);
    x.addProperty("compressedMana", CompressionRules.discounted(cost));
    return x;
  }

  static String state(String value) {
    return switch (value) {
      case "COMPLETE" -> "完了・欠片保管庫へ配送済み";
      case "DEBITED" -> "支払済み・配送待ち（更新で再配送）";
      case "REVIEW" -> "決済結果の確認が必要です。運営へ連絡してください";
      case "DECLINED", "FAILED" -> "決済不成立";
      case "PAID" -> "MONA受取済み";
      default -> "処理中";
    };
  }

  void admin(org.bukkit.command.CommandSender sender, String[] args) {
    if (!sender.isOp()) {
      sender.sendMessage("§cOP専用です");
      return;
    }
    try {
      if (args.length == 2 && args[1].equals("review")) {
        market.review().forEach(sender::sendMessage);
        return;
      }
      if (args.length == 4
          && (args[1].equals("resolve") || args[1].equals("payoutresolve"))
          && Set.of("paid", "unpaid").contains(args[3])) {
        market.resolve(
            UUID.fromString(args[2]), args[3].equals("paid"), args[1].equals("payoutresolve"));
        sender.sendMessage("決済記録を更新しました");
        return;
      }
      sender.sendMessage(
          "/msf market review | resolve <UUID> paid|unpaid | payoutresolve <UUID> paid|unpaid"
              + " （Vault履歴を照合後に実行）");
    } catch (RuntimeException e) {
      sender.sendMessage("§c" + e.getMessage());
    }
  }

  static String text(JsonObject q, String key) {
    return q.has(key) ? q.get(key).getAsString() : "";
  }

  private static String limited(JsonObject q, String key, int max) {
    String s = text(q, key).strip();
    if (s.length() > max || s.chars().anyMatch(Character::isISOControl))
      throw new IllegalArgumentException("入力が長すぎるか、制御文字が含まれています");
    return s;
  }

  private static UUID uuid(JsonObject q, String key) {
    return UUID.fromString(text(q, key));
  }

  public void close() throws Exception {
    market.close();
  }
}
