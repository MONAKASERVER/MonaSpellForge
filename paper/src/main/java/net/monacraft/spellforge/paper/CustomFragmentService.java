package net.monacraft.spellforge.paper;

import com.google.gson.*;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import net.monacraft.spellforge.compiler.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Templates are immutable revisions. A macro node resolves through an issued instance, never client
 * parameters.
 */
final class CustomFragmentService implements AutoCloseable {
  record Reference(UUID id, int revision) {}

  record Template(
      UUID id,
      int revision,
      UUID author,
      String name,
      String description,
      String icon,
      String policy,
      boolean visible,
      boolean editable,
      boolean copyable,
      int generation,
      boolean operatorOnly,
      List<Reference> dependencies,
      Circuit body) {
    Template {
      dependencies = dependencies == null ? List.of() : List.copyOf(dependencies);
    }
  }

  private final Connection connection;
  private final DefaultFragmentService fragments;
  private final SpellDatabase database;
  private final Gson gson =
      new GsonBuilder()
          .registerTypeAdapter(
              Instant.class,
              (JsonSerializer<Instant>) (v, t, c) -> new JsonPrimitive(v.toEpochMilli()))
          .registerTypeAdapter(
              Instant.class,
              (JsonDeserializer<Instant>) (v, t, c) -> Instant.ofEpochMilli(v.getAsLong()))
          .create();

  CustomFragmentService(
      org.bukkit.plugin.Plugin plugin, DefaultFragmentService fragments, SpellDatabase database)
      throws Exception {
    this.fragments = fragments;
    this.database = database;
    connection =
        DriverManager.getConnection(
            "jdbc:sqlite:" + plugin.getDataFolder().toPath().resolve("custom-fragments.sqlite"));
    try (Statement s = connection.createStatement()) {
      s.execute("PRAGMA journal_mode=WAL");
      s.execute(
          "CREATE TABLE IF NOT EXISTS templates(id TEXT,revision INTEGER,author TEXT,json"
              + " TEXT,PRIMARY KEY(id,revision))");
      s.execute(
          "CREATE TABLE IF NOT EXISTS tokens(instance TEXT PRIMARY KEY,template TEXT,revision"
              + " INTEGER,owner TEXT)");
      s.execute(
          "CREATE TABLE IF NOT EXISTS licenses(template TEXT,player TEXT,PRIMARY"
              + " KEY(template,player))");
    }
  }

  Template get(UUID id, int revision) {
    try (PreparedStatement s =
        connection.prepareStatement("SELECT json FROM templates WHERE id=? AND revision=?")) {
      s.setString(1, id.toString());
      s.setInt(2, revision);
      try (ResultSet r = s.executeQuery()) {
        return r.next() ? gson.fromJson(r.getString(1), Template.class) : null;
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  Circuit expand(Circuit outer) {
    return CustomFragmentExpander.expand(
        outer,
        node -> {
          try (PreparedStatement s =
              connection.prepareStatement(
                  "SELECT template,revision FROM tokens WHERE instance=? AND owner=?")) {
            s.setString(1, node.fragmentInstanceId().toString());
            s.setString(2, outer.ownerId().toString());
            try (ResultSet r = s.executeQuery()) {
              if (!r.next()) throw new IllegalArgumentException("CUSTOM_TOKEN: 使用権がありません");
              Template t = get(UUID.fromString(r.getString(1)), r.getInt(2));
              if (t == null
                  || !allowed(t, outer.ownerId())
                  || t.operatorOnly()
                      && (Bukkit.getPlayer(outer.ownerId()) == null
                          || !Bukkit.getPlayer(outer.ownerId()).isOp()))
                throw new IllegalArgumentException("CUSTOM_LICENSE: 使用許可がありません");
              return t.body();
            }
          } catch (SQLException e) {
            throw new IllegalStateException(e);
          }
        });
  }

  private boolean allowed(Template t, UUID owner) {
    if (t.policy().equals("TRANSFERABLE") && !t.author().equals(owner) && !owns(t, owner))
      return false;
    if (!allowedSingle(t, owner)) return false;
    for (Reference ref : t.dependencies()) {
      Template dependency = get(ref.id(), ref.revision());
      if (dependency == null || !allowedSingle(dependency, owner)) return false;
    }
    return true;
  }

  private boolean canReceive(Template t, UUID owner) {
    if (!allowedSingle(t, owner)) return false;
    for (Reference ref : t.dependencies()) {
      Template dependency = get(ref.id(), ref.revision());
      if (dependency == null || !allowedSingle(dependency, owner)) return false;
    }
    return true;
  }

  private List<Reference> dependencies(Circuit body) {
    Set<Reference> references = new LinkedHashSet<>();
    for (CircuitNode node : body.nodes())
      if (node.fragmentId().equals("CUSTOM_FRAGMENT")) {
        Template child = templateFor(node.fragmentInstanceId(), body.ownerId());
        if (child == null) throw new IllegalArgumentException("内部欠片の使用権がありません");
        references.add(new Reference(child.id(), child.revision()));
        references.addAll(child.dependencies());
      }
    for (Reference ref : references) {
      Template dependency = get(ref.id(), ref.revision());
      if (dependency == null
          || !allowedSingle(dependency, body.ownerId())
          || !dependency.copyable() && !dependency.author().equals(body.ownerId()))
        throw new IllegalArgumentException("内部欠片の使用・複製許可がありません");
    }
    return List.copyOf(references);
  }

  private boolean allowedSingle(Template t, UUID owner) {
    if (t.author().equals(owner)
        || t.policy().equals("PUBLIC")
        || t.policy().equals("TRANSFERABLE")) return true;
    if (t.policy().equals("PRIVATE")) return false;
    try (PreparedStatement s =
        connection.prepareStatement("SELECT 1 FROM licenses WHERE template=? AND player=?")) {
      s.setString(1, t.id().toString());
      s.setString(2, owner.toString());
      try (ResultSet r = s.executeQuery()) {
        return r.next();
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  void createFromEquipment(Player player,Circuit body,net.monacraft.spellforge.api.CircuitService circuits){
    if(body==null||!body.ownerId().equals(player.getUniqueId())||!(circuits instanceof DefaultCircuitService service?service.validate(body,player.isOp()):circuits.validate(body)).valid())throw new IllegalArgumentException("有効な所有術式を選択してください");
    Template template=new Template(UUID.randomUUID(),1,player.getUniqueId(),body.name(),"賢者の石で生成した創造欠片","AMETHYST_SHARD","TRANSFERABLE",false,false,false,generation(body),operatorOnly(body),dependencies(body),expand(body));
    try{put(template);issue(player,template);}catch(SQLException error){throw new IllegalStateException("欠片の保存に失敗しました",error);}
  }

  void command(Player p, String[] args, net.monacraft.spellforge.api.CircuitService circuits) {
    try {
      if (args.length < 2) {
        p.sendMessage(
            "/msf custom create <circuit-uuid> <PRIVATE|TRANSFERABLE|PUBLIC|LICENSED> <visible>"
                + " <editable> <copyable> <icon> <name> | issue <id> <revision> | give <player> |"
                + " inspect <id> <revision> | license <id> <player> | revise <id> <circuit-uuid>");
        return;
      }
      switch (args[1].toLowerCase(Locale.ROOT)) {
        case "list" -> {
          try (Statement query = connection.createStatement();
              ResultSet rows =
                  query.executeQuery(
                      "SELECT json FROM templates WHERE revision=(SELECT MAX(revision) FROM"
                          + " templates newer WHERE newer.id=templates.id) ORDER BY rowid DESC"
                          + " LIMIT 200")) {
            while (rows.next()) {
              Template t = gson.fromJson(rows.getString(1), Template.class);
              if (t.author().equals(p.getUniqueId())
                  || t.policy().equals("PUBLIC")
                  || owns(t, p.getUniqueId())
                  || t.policy().equals("LICENSED") && allowed(t, p.getUniqueId()))
                p.sendMessage(t.name() + " v" + t.revision() + " / " + t.policy() + " / " + t.id());
            }
          }
        }

        case "create" -> {
          if (args.length < 9) throw new IllegalArgumentException("createの引数が不足しています");
          Circuit body = circuits.getCircuit(UUID.fromString(args[2])).orElseThrow();
          if (!body.ownerId().equals(p.getUniqueId())
              || !(circuits instanceof DefaultCircuitService svc
                      ? svc.validate(body, p.isOp())
                      : circuits.validate(body))
                  .valid()) throw new IllegalArgumentException("自分の有効な保存済み回路を指定してください");
          String policy = args[3].toUpperCase(Locale.ROOT);
          if (!Set.of("PRIVATE", "TRANSFERABLE", "PUBLIC", "LICENSED").contains(policy))
            throw new IllegalArgumentException("公開設定が不正です");
          Material icon = Material.matchMaterial(args[7]);
          if (icon == null || !icon.isItem()) throw new IllegalArgumentException("アイコンが不正です");
          int generation = generation(body);
          Circuit frozen = expand(body);
          String[] labels =
              String.join(" ", Arrays.copyOfRange(args, 8, args.length)).split("\\|", 2);
          Template t =
              new Template(
                  UUID.randomUUID(),
                  1,
                  p.getUniqueId(),
                  labels[0].strip(),
                  labels.length > 1 ? labels[1].strip() : body.name(),
                  icon.name(),
                  policy,
                  Boolean.parseBoolean(args[4]),
                  Boolean.parseBoolean(args[5]),
                  Boolean.parseBoolean(args[6]),
                  generation,
                  operatorOnly(body),
                  dependencies(body),
                  frozen);
          put(t);
          p.sendMessage("カスタム欠片を登録しました: " + t.id() + " rev.1");
          issue(p, t);
        }
        case "issue" -> {
          Template t =
              Objects.requireNonNull(
                  get(UUID.fromString(args[2]), Integer.parseInt(args[3])), "欠片が見つかりません");
          if (!allowed(t, p.getUniqueId())
              || !t.author().equals(p.getUniqueId())
                  && (!t.copyable()
                      || t.policy().equals("TRANSFERABLE") && !owns(t, p.getUniqueId())))
            throw new IllegalArgumentException("複製・取得の許可がありません");
          issue(p, t);
        }
        case "give" -> {
          Player target = Objects.requireNonNull(Bukkit.getPlayerExact(args[2]), "相手がオンラインではありません");
          ItemStack old = p.getInventory().getItemInMainHand();
          var validation = fragments.validateItem(old, p);
          if (!validation.valid() || !validation.instance().fragmentId().equals("CUSTOM_FRAGMENT"))
            throw new IllegalArgumentException("譲渡する創造欠片を手に持ってください");
          UUID instance = validation.instance().instanceId();
          Template t = templateFor(instance, p.getUniqueId());
          if (t == null || !canReceive(t, target.getUniqueId()) || t.policy().equals("PRIVATE"))
            throw new IllegalArgumentException("譲渡の許可がありません");
          connection.setAutoCommit(false);
          try {
            issue(target, t);
            try (PreparedStatement delete =
                connection.prepareStatement("DELETE FROM tokens WHERE instance=?")) {
              delete.setString(1, instance.toString());
              delete.executeUpdate();
            }
            connection.commit();
          } catch (Exception failure) {
            connection.rollback();
            throw failure;
          } finally {
            connection.setAutoCommit(true);
          }
          p.getInventory().setItemInMainHand(null);
          p.sendMessage("創造欠片を譲渡しました（旧個体の使用権は失効）");
        }
        case "fork" -> {
          Template old =
              Objects.requireNonNull(get(UUID.fromString(args[2]), Integer.parseInt(args[3])));
          Circuit edited = circuits.getCircuit(UUID.fromString(args[4])).orElseThrow();
          if (!allowed(old, p.getUniqueId())
              || !old.editable()
              || !edited.ownerId().equals(p.getUniqueId())
              || !(circuits instanceof DefaultCircuitService svc
                      ? svc.validate(edited, p.isOp())
                      : circuits.validate(edited))
                  .valid()) throw new IllegalArgumentException("編集・複製の許可がありません");
          Template fork =
              new Template(
                  UUID.randomUUID(),
                  1,
                  p.getUniqueId(),
                  edited.name(),
                  old.description(),
                  old.icon(),
                  "PRIVATE",
                  true,
                  true,
                  true,
                  generation(edited),
                  operatorOnly(edited),
                  dependencies(edited),
                  expand(edited));
          UUID replaced = null;
          if (!old.copyable()) {
            var held = fragments.validateItem(p.getInventory().getItemInMainHand(), p);
            if (!held.valid()) throw new IllegalArgumentException("編集する個体を手に持ってください");
            Template original = templateFor(held.instance().instanceId(), p.getUniqueId());
            if (original == null
                || !original.id().equals(old.id())
                || original.revision() != old.revision())
              throw new IllegalArgumentException("編集する個体が一致しません");
            replaced = held.instance().instanceId();
          }
          if (replaced != null) {
            ItemStack[] before =
                Arrays.stream(p.getInventory().getContents())
                    .map(item -> item == null ? null : item.clone())
                    .toArray(ItemStack[]::new);
            connection.setAutoCommit(false);
            try {
              put(fork);
              try (PreparedStatement retire =
                  connection.prepareStatement("DELETE FROM tokens WHERE instance=?")) {
                retire.setString(1, replaced.toString());
                retire.executeUpdate();
              }
              p.getInventory().setItemInMainHand(null);
              issue(p, fork);
              connection.commit();
            } catch (Exception failure) {
              connection.rollback();
              p.getInventory().setContents(before);
              throw failure;
            } finally {
              connection.setAutoCommit(true);
            }
          } else {
            put(fork);
            issue(p, fork);
          }
          p.sendMessage("改造した欠片を別IDで登録しました: " + fork.id());
        }
        case "inspect" -> {
          Template t =
              Objects.requireNonNull(get(UUID.fromString(args[2]), Integer.parseInt(args[3])));
          p.sendMessage(
              t.name() + " by " + t.author() + " rev." + t.revision() + " / " + t.policy());
          if (p.isOp()
              || t.author().equals(p.getUniqueId())
              || (t.visible() || t.editable()) && allowed(t, p.getUniqueId()))
            p.sendMessage(gson.toJson(t.body()));
          else p.sendMessage("内部回路は非公開です");
        }
        case "license", "unlicense" -> {
          UUID id = UUID.fromString(args[2]);
          Player target = Bukkit.getPlayerExact(args[3]);
          UUID targetId = target == null ? UUID.fromString(args[3]) : target.getUniqueId();
          Template t = get(id, 1);
          if (t == null || !t.author().equals(p.getUniqueId()))
            throw new IllegalArgumentException("作成者のみ許可できます");
          try (PreparedStatement s =
              connection.prepareStatement(
                  args[1].equalsIgnoreCase("unlicense")
                      ? "DELETE FROM licenses WHERE template=? AND player=?"
                      : "INSERT OR IGNORE INTO licenses VALUES(?,?)")) {
            s.setString(1, id.toString());
            s.setString(2, targetId.toString());
            s.executeUpdate();
          }
          p.sendMessage(args[1].equalsIgnoreCase("unlicense") ? "使用許可を取り消しました" : "使用許可を追加しました");
        }
        case "revise" -> {
          UUID id = UUID.fromString(args[2]);
          Template old = get(id, 1);
          Circuit body = circuits.getCircuit(UUID.fromString(args[3])).orElseThrow();
          if (old == null
              || !old.author().equals(p.getUniqueId())
              || !body.ownerId().equals(p.getUniqueId())
              || !(circuits instanceof DefaultCircuitService svc
                      ? svc.validate(body, p.isOp())
                      : circuits.validate(body))
                  .valid()) throw new IllegalArgumentException("自分の有効な回路を指定してください");
          int revision = 1;
          while (get(id, revision) != null) revision++;
          put(
              new Template(
                  id,
                  revision,
                  old.author(),
                  old.name(),
                  old.description(),
                  old.icon(),
                  old.policy(),
                  old.visible(),
                  old.editable(),
                  old.copyable(),
                  generation(body),
                  operatorOnly(body),
                  dependencies(body),
                  expand(body)));
          p.sendMessage("新しい改版を登録しました: rev." + revision + "（既存配布品は変更されません）");
        }
        default -> throw new IllegalArgumentException("未対応の操作です");
      }
    } catch (Exception e) {
      p.sendMessage("カスタム欠片: " + Objects.toString(e.getMessage(), "引数が不正です"));
    }
  }

  private boolean owns(Template t, UUID owner) {
    try (PreparedStatement s =
        connection.prepareStatement(
            "SELECT 1 FROM tokens WHERE template=? AND revision=? AND owner=? LIMIT 1")) {
      s.setString(1, t.id().toString());
      s.setInt(2, t.revision());
      s.setString(3, owner.toString());
      try (ResultSet r = s.executeQuery()) {
        return r.next();
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  private Template templateFor(UUID instance, UUID owner) {
    try (PreparedStatement s =
        connection.prepareStatement(
            "SELECT template,revision FROM tokens WHERE instance=? AND owner=?")) {
      s.setString(1, instance.toString());
      s.setString(2, owner.toString());
      try (ResultSet r = s.executeQuery()) {
        return r.next() ? get(UUID.fromString(r.getString(1)), r.getInt(2)) : null;
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  private boolean operatorOnly(Circuit body) {
    for (CircuitNode node : body.nodes()) {
      if (net.monacraft.spellforge.catalog.ExpansionCatalog.operatorOnly(node.fragmentId()))
        return true;
      if (node.fragmentId().equals("CUSTOM_FRAGMENT")) {
        Template t = templateFor(node.fragmentInstanceId(), body.ownerId());
        if (t == null || t.operatorOnly()) return true;
      }
    }
    return false;
  }

  private int generation(Circuit body) {
    if (body.nodes().stream().anyMatch(n -> n.fragmentId().equals("ARCSYS_CORE")))
      throw new IllegalArgumentException("演算核は個別のDBバインドを持つため創造欠片へ封入できません");
    int depth = 1;
    for (CircuitNode node : body.nodes())
      if (node.fragmentId().equals("CUSTOM_FRAGMENT")) {
        Template t = templateFor(node.fragmentInstanceId(), body.ownerId());
        if (t == null) throw new IllegalArgumentException("内部欠片の使用権がありません");
        depth = Math.max(depth, t.generation() + 1);
        if (!t.copyable() && !t.author().equals(body.ownerId()))
          throw new IllegalArgumentException("内部欠片は複製禁止です");
      }
    if (depth > 3) throw new IllegalArgumentException("創造欠片の入れ子は3階層までです");
    return depth;
  }

  Map<String, String> names(UUID owner, Set<UUID> instances) {
    Map<String, String> result = new HashMap<>();
    for (UUID id : instances) {
      Template t = templateFor(id, owner);
      if (t != null) result.put(id.toString(), t.name() + " v" + t.revision());
    }
    return result;
  }

  void appraise(Player p) {
    if (!p.isOp()) return;
    var item = fragments.validateItem(p.getInventory().getItemInMainHand(), null);
    if (!item.valid()) {
      p.sendMessage("鑑定する創造欠片を手に持ってください");
      return;
    }
    Template t = templateFor(item.instance().instanceId(), item.instance().ownerId());
    if (t != null) p.sendMessage(gson.toJson(t));
  }

  private void put(Template t) throws SQLException {
    if (t.name().isBlank() || t.name().length() > 64 || t.description().length() > 256)
      throw new IllegalArgumentException("名前は1～64文字、説明は256文字までです");
    try (PreparedStatement s =
        connection.prepareStatement("INSERT INTO templates VALUES(?,?,?,?)")) {
      s.setString(1, t.id().toString());
      s.setInt(2, t.revision());
      s.setString(3, t.author().toString());
      s.setString(4, gson.toJson(t));
      s.executeUpdate();
    }
  }

  private void issue(Player p, Template t) throws SQLException {
    if (t.operatorOnly() && !p.isOp()) throw new IllegalArgumentException("OP専用の内部回路が含まれています");
    if (p.getInventory().firstEmpty() < 0) throw new IllegalArgumentException("インベントリを1枠空けてください");
    ItemStack item =
        fragments
            .createItems(p, "CUSTOM_FRAGMENT", 1, 1, "custom:" + t.id() + ":" + t.revision())
            .getFirst();
    UUID instance = fragments.instanceIdUnchecked(item);
    try (PreparedStatement s = connection.prepareStatement("INSERT INTO tokens VALUES(?,?,?,?)")) {
      s.setString(1, instance.toString());
      s.setString(2, t.id().toString());
      s.setInt(3, t.revision());
      s.setString(4, p.getUniqueId().toString());
      s.executeUpdate();
    }
    item.setType(Objects.requireNonNull(Material.matchMaterial(t.icon())));
    var meta = item.getItemMeta();
    meta.displayName(net.kyori.adventure.text.Component.text(t.name() + " v" + t.revision()));
    meta.lore(
        List.of(
            net.kyori.adventure.text.Component.text(t.description()),
            net.kyori.adventure.text.Component.text("作成者 " + t.author() + " / " + t.policy()),
            net.kyori.adventure.text.Component.text("ID " + t.id() + " v" + t.revision()),
            net.kyori.adventure.text.Component.text(
                "世代 " + t.generation() + " / " + t.body().nodes().size() + "ノード"),
            net.kyori.adventure.text.Component.text(t.visible() ? "内部公開" : "内部非公開")));
    item.setItemMeta(meta);
    p.getInventory().addItem(item);
  }

  @Override
  public void close() throws SQLException {
    connection.close();
  }
}
