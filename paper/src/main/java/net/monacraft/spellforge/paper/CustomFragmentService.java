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
      Circuit body,
      boolean approvedMana) {
    Template {
      dependencies = dependencies == null ? List.of() : List.copyOf(dependencies);
    }
  }

  private final Connection connection;
  private final DefaultFragmentService fragments;
  private final SpellDatabase database;
  private final CircuitCompiler costCompiler;
  private final net.monacraft.spellforge.catalog.FragmentCatalog costCatalog;
  private final Map<Reference, net.monacraft.spellforge.model.CustomFragmentInfo> infoCache =
      new LinkedHashMap<>(64, .75f, true) {
        @Override
        protected boolean removeEldestEntry(
            Map.Entry<Reference, net.monacraft.spellforge.model.CustomFragmentInfo> entry) {
          return size() > 2048;
        }
      };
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
      org.bukkit.plugin.Plugin plugin,
      DefaultFragmentService fragments,
      SpellDatabase database,
      net.monacraft.spellforge.catalog.FragmentCatalog catalog)
      throws Exception {
    this.fragments = fragments;
    this.database = database;
    costCatalog = catalog;
    costCompiler = new CircuitCompiler(catalog);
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
      s.execute(
          "CREATE INDEX IF NOT EXISTS custom_source ON"
              + " templates(author,json_extract(json,'$.body.circuitId'),json_extract(json,'$.body.revision'))");
      s.execute(
          "CREATE TABLE IF NOT EXISTS custom_visibility(owner TEXT,template TEXT,hidden"
              + " INTEGER,PRIMARY KEY(owner,template))");
      s.execute(
          "CREATE TABLE IF NOT EXISTS custom_revisions(request TEXT PRIMARY KEY,owner TEXT,template"
              + " TEXT,revision INTEGER,instance TEXT,delivered INTEGER NOT NULL DEFAULT 0)");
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
    var player = Bukkit.getPlayer(outer.ownerId());
    return expand(outer, player != null && player.isOp());
  }

  Circuit expand(Circuit outer, boolean operator) {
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
              if (t == null || !allowed(t, outer.ownerId()) || t.operatorOnly() && !operator)
                throw new IllegalArgumentException("CUSTOM_LICENSE: 使用許可がありません");
              Circuit body = CompressionRules.clean(t.body());
              CompressionRules.requireBody(body);
              var compiled = costCompiler.compile(body, operator || t.approvedMana());
              if (!compiled.valid()) throw new IllegalArgumentException("内部回路が無効です");
              double cost = CompressionRules.discounted(compiled.spell().manaCost());
              var nodes = new ArrayList<CircuitNode>();
              boolean marked = false;
              for (var n : body.nodes()) {
                var params = new HashMap<>(n.parameters());
                if (!marked && costCompilerCatalogCategory(n) != Category.TRIGGER) {
                  params.put("macro_fixed_mana", Double.toString(cost));
                  params.put("macro_source_mana", Double.toString(compiled.spell().manaCost()));
                  marked = true;
                }
                nodes.add(
                    new CircuitNode(
                        n.nodeId(),
                        n.slotIndex(),
                        n.fragmentInstanceId(),
                        n.fragmentId(),
                        n.level(),
                        params,
                        n.uiX(),
                        n.uiY()));
              }
              return body.withContent(nodes, body.edges());
            }
          } catch (SQLException e) {
            throw new IllegalStateException(e);
          }
        });
  }

  private boolean allowed(Template t, UUID owner) {
    if (t.policy().equals("AUTHOR_SALE") && !t.author().equals(owner)) return owns(t, owner);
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
    if (t.policy().equals("AUTHOR_SALE")) return false;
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
    if (t.policy().equals("PRIVATE") || t.policy().equals("AUTHOR_SALE")) return false;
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

  void createFromEquipment(
      Player player, Circuit body, net.monacraft.spellforge.api.CircuitService circuits) {
    if (body == null
        || !body.ownerId().equals(player.getUniqueId())
        || !(circuits instanceof DefaultCircuitService service
                ? service.validate(body, player.isOp())
                : circuits.validate(body))
            .valid()) throw new IllegalArgumentException("有効な所有術式を選択してください");
    Template template =
        new Template(
            UUID.randomUUID(),
            1,
            player.getUniqueId(),
            body.name(),
            "賢者の石で生成した創造欠片",
            "AMETHYST_SHARD",
            "TRANSFERABLE",
            false,
            false,
            false,
            generation(body),
            operatorOnly(body),
            dependencies(body),
            expand(body),
            player.isOp());
    try {
      put(template);
      issue(player, template);
    } catch (SQLException error) {
      throw new IllegalStateException("欠片の保存に失敗しました", error);
    }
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
                  frozen,
                  p.isOp());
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
                  expand(edited),
                  p.isOp());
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
                  expand(body),
                  p.isOp()));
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

  net.monacraft.spellforge.model.CustomCircuitView circuitView(Player player,UUID instance){
    Template t=templateFor(instance,player.getUniqueId());
    if(t==null&&player.isOp())try(var q=connection.prepareStatement("SELECT template,revision FROM tokens WHERE instance=?")){
      q.setString(1,instance.toString());try(var r=q.executeQuery()){if(r.next())t=get(UUID.fromString(r.getString(1)),r.getInt(2));}
    }catch(SQLException failure){throw new IllegalStateException(failure);}
    if(t==null)throw new IllegalArgumentException("この創造欠片の所持・使用権を確認できません");
    if(!(player.isOp()||t.author().equals(player.getUniqueId())||(t.visible()||t.editable())&&allowed(t,player.getUniqueId())))
      throw new IllegalArgumentException("作成者が内部回路を非公開にしています。閲覧権限がありません");
    return new net.monacraft.spellforge.model.CustomCircuitView(instance,t.name(),t.revision(),t.body());
  }

  private boolean operatorOnly(Circuit body) {
    for (CircuitNode node : body.nodes()) {
      if (Boolean.parseBoolean(node.parameters().get("requires_operator"))) return true;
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
    CompressionRules.requireBody(body);
    return 1;
  }

  private Category costCompilerCatalogCategory(CircuitNode n) {
    return costCatalog.get(n.fragmentId()).category();
  }

  Map<String, Boolean> hiddenInstances(UUID owner, Set<UUID> instances) {
    var hidden = new HashSet<UUID>();
    try (var q =
        connection.prepareStatement(
            "SELECT template FROM custom_visibility WHERE owner=? AND hidden=1")) {
      q.setString(1, owner.toString());
      try (var r = q.executeQuery()) {
        while (r.next()) hidden.add(UUID.fromString(r.getString(1)));
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
    var result = new HashMap<String, Boolean>();
    for (var instance : instances) {
      var t = templateFor(instance, owner);
      if (t != null) result.put(instance.toString(), hidden.contains(t.id()));
    }
    return result;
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
    CompressionRules.requireBody(t.body());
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
    refreshItem(p, instance, item);
    p.getInventory().addItem(item);
  }

  List<Template> authored(UUID owner, int page) {
    var result = new ArrayList<Template>();
    try (var q =
        connection.prepareStatement(
            "SELECT json FROM templates t WHERE author=? AND revision=(SELECT MAX(revision) FROM"
                + " templates x WHERE x.id=t.id) ORDER BY rowid DESC LIMIT 8 OFFSET ?")) {
      q.setString(1, owner.toString());
      q.setInt(2, Math.max(0, page) * 8);
      try (var rows = q.executeQuery()) {
        while (rows.next()) result.add(gson.fromJson(rows.getString(1), Template.class));
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
    return result;
  }

  // All management lookups are author scoped; old issued tokens remain immutable.
  Template requireAuthor(UUID owner, UUID id, int revision) {
    Template t = get(id, revision);
    if (t == null || !t.author().equals(owner))
      throw new IllegalArgumentException("作成者だけがこの欠片を管理できます");
    return t;
  }

  List<Template> managed(UUID owner, int page, boolean hidden, String search) {
    var result = new ArrayList<Template>();
    try (var q =
        connection.prepareStatement(
            "SELECT t.json FROM templates t LEFT JOIN custom_visibility v ON v.template=t.id AND"
                + " v.owner=t.author WHERE t.author=? AND t.revision=(SELECT MAX(x.revision) FROM"
                + " templates x WHERE x.id=t.id) AND COALESCE(v.hidden,0)=? AND"
                + " instr(lower(json_extract(t.json,'$.name') || ' ' ||"
                + " json_extract(t.json,'$.description')),lower(?))>0 ORDER BY t.rowid DESC LIMIT 9"
                + " OFFSET ?")) {
      q.setString(1, owner.toString());
      q.setInt(2, hidden ? 1 : 0);
      q.setString(3, search);
      q.setInt(4, Math.clamp(page, 0, 100000) * 8);
      try (var r = q.executeQuery()) {
        while (r.next()) result.add(gson.fromJson(r.getString(1), Template.class));
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
    return result;
  }

  List<Template> history(UUID owner, UUID id, int page) {
    requireAuthor(owner, id, 1);
    var result = new ArrayList<Template>();
    try (var q =
        connection.prepareStatement(
            "SELECT json FROM templates WHERE author=? AND id=? ORDER BY revision DESC LIMIT 9"
                + " OFFSET ?")) {
      q.setString(1, owner.toString());
      q.setString(2, id.toString());
      q.setInt(3, Math.clamp(page, 0, 100000) * 8);
      try (var r = q.executeQuery()) {
        while (r.next()) result.add(gson.fromJson(r.getString(1), Template.class));
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
    return result;
  }

  void visibility(UUID owner, UUID id, boolean hidden) {
    requireAuthor(owner, id, 1);
    try (var q =
        connection.prepareStatement(
            "INSERT INTO custom_visibility VALUES(?,?,?) ON CONFLICT(owner,template) DO UPDATE SET"
                + " hidden=excluded.hidden")) {
      q.setString(1, owner.toString());
      q.setString(2, id.toString());
      q.setInt(3, hidden ? 1 : 0);
      q.executeUpdate();
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  int ownedCount(UUID owner, UUID id, int revision) {
    try (var q =
        connection.prepareStatement(
            "SELECT COUNT(*) FROM tokens WHERE owner=? AND template=? AND revision=?")) {
      q.setString(1, owner.toString());
      q.setString(2, id.toString());
      q.setInt(3, revision);
      try (var r = q.executeQuery()) {
        return r.next() ? r.getInt(1) : 0;
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  int storedCount(UUID owner, UUID id, int revision) {
    var stored = new HashSet<UUID>();
    for (var f : database.storedFragments(owner)) stored.add(f.instanceId());
    int count = 0;
    try (var q =
        connection.prepareStatement(
            "SELECT instance FROM tokens WHERE owner=? AND template=? AND revision=?")) {
      q.setString(1, owner.toString());
      q.setString(2, id.toString());
      q.setInt(3, revision);
      try (var r = q.executeQuery()) {
        while (r.next()) if (stored.contains(UUID.fromString(r.getString(1)))) count++;
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
    return count;
  }

  Template reviseCompressed(
      Player player,
      UUID id,
      int expectedRevision,
      Circuit source,
      String name,
      String description,
      UUID request) {
    UUID owner = player.getUniqueId();
    requireAuthor(owner, id, 1);
    // Replay resolves the recorded version before checking the now-incremented head.
    try (var q =
        connection.prepareStatement(
            "SELECT template,revision,instance FROM custom_revisions WHERE request=? AND"
                + " owner=?")) {
      q.setString(1, request.toString());
      q.setString(2, owner.toString());
      try (var r = q.executeQuery()) {
        if (r.next()) {
          if (!r.getString(1).equals(id.toString()))
            throw new IllegalArgumentException("要求IDが一致しません");
          Template done = get(id, r.getInt(2));
          grantVirtual(owner, id, done.revision(), UUID.fromString(r.getString(3)));
          revisionDelivered(UUID.fromString(r.getString(3)));
          return done;
        }
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
    generation(source);
    if (!source.ownerId().equals(owner) || !costCompiler.compile(source, player.isOp()).valid())
      throw new IllegalArgumentException("自分の有効な保存済み回路を指定してください");
    Template head;
    try (var q = connection.prepareStatement("SELECT MAX(revision) FROM templates WHERE id=?")) {
      q.setString(1, id.toString());
      try (var r = q.executeQuery()) {
        r.next();
        head = requireAuthor(owner, id, r.getInt(1));
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
    if (head.revision() != expectedRevision)
      throw new IllegalArgumentException("最新版が更新されています。一覧を更新してください");
    Circuit clean = CompressionRules.clean(source);
    if (gson.toJson(head.body()).equals(gson.toJson(clean))
        && head.name().equals(name)
        && head.description().equals(description))
      throw new IllegalArgumentException("内容が同じため改版は不要です");
    boolean opOnly = operatorOnly(source) || !costCompiler.compile(source).valid();
    Template next =
        new Template(
            id,
            head.revision() + 1,
            owner,
            name,
            description,
            head.icon(),
            opOnly ? "PRIVATE" : "AUTHOR_SALE",
            head.visible(),
            head.editable(),
            head.copyable(),
            1,
            opOnly,
            List.of(),
            clean,
            player.isOp());
    UUID instance =
        UUID.nameUUIDFromBytes(
            (owner + ":revision:" + request).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    try {
      connection.setAutoCommit(false);
      try {
        put(next);
        try (var q =
            connection.prepareStatement(
                "INSERT INTO custom_revisions(request,owner,template,revision,instance)"
                    + " VALUES(?,?,?,?,?)")) {
          q.setString(1, request.toString());
          q.setString(2, owner.toString());
          q.setString(3, id.toString());
          q.setInt(4, next.revision());
          q.setString(5, instance.toString());
          q.executeUpdate();
        }
        connection.commit();
      } catch (Exception e) {
        connection.rollback();
        throw e;
      } finally {
        connection.setAutoCommit(true);
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
    grantVirtual(owner, id, next.revision(), instance);
    revisionDelivered(instance);
    return next;
  }

  private void revisionDelivered(UUID instance) {
    try (var q =
        connection.prepareStatement("UPDATE custom_revisions SET delivered=1 WHERE instance=?")) {
      q.setString(1, instance.toString());
      q.executeUpdate();
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  Template compress(Player player, Circuit source, String name, String description, UUID request) {
    generation(source);
    if (!source.ownerId().equals(player.getUniqueId()))
      throw new IllegalArgumentException("自分の保存済み回路を選択してください");
    var result = costCompiler.compile(source, player.isOp());
    if (!result.valid()) throw new IllegalArgumentException("回路の検証を通してから圧縮してください");
    // A fresh UI request must not duplicate an unchanged compression of the same saved source.
    try (var q =
        connection.prepareStatement(
            "SELECT json FROM templates WHERE author=? AND json_extract(json,'$.body.circuitId')=?"
                + " AND json_extract(json,'$.body.revision')=? ORDER BY rowid DESC")) {
      q.setString(1, player.getUniqueId().toString());
      q.setString(2, source.circuitId().toString());
      q.setLong(3, source.revision());
      try (var r = q.executeQuery()) {
        String bodyJson = gson.toJson(CompressionRules.clean(source));
        while (r.next()) {
          Template old = gson.fromJson(r.getString(1), Template.class);
          if (old.name().equals(name)
              && old.description().equals(description)
              && gson.toJson(old.body()).equals(bodyJson)) return old;
        }
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
    UUID id =
        UUID.nameUUIDFromBytes(
            (player.getUniqueId() + ":compress:" + request)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    Template t = get(id, 1);
    if (t == null) {
      try (var q =
          connection.prepareStatement(
              "SELECT t.json FROM templates t WHERE t.author=? AND"
                  + " json_extract(t.json,'$.body.circuitId')=? AND EXISTS(SELECT 1 FROM tokens k"
                  + " WHERE k.template=t.id AND k.instance=t.id) ORDER BY t.revision DESC LIMIT"
                  + " 1")) {
        q.setString(1, player.getUniqueId().toString());
        q.setString(2, source.circuitId().toString());
        try (var r = q.executeQuery()) {
          if (r.next()) {
            Template old = gson.fromJson(r.getString(1), Template.class);
            throw new IllegalArgumentException(
                "この回路は既に圧縮済みです。欠片管理 → 「"
                    + old.name()
                    + "」 → 新版を作成 を使ってください（ID "
                    + old.id().toString().substring(0, 8)
                    + "）");
          }
        }
      } catch (SQLException e) {
        throw new IllegalStateException(e);
      }
      t =
          new Template(
              id,
              1,
              player.getUniqueId(),
              name,
              description,
              "AMETHYST_SHARD",
              (operatorOnly(source) || !costCompiler.compile(source).valid())
                  ? "PRIVATE"
                  : "AUTHOR_SALE",
              false,
              false,
              false,
              1,
              (operatorOnly(source) || !costCompiler.compile(source).valid()),
              List.of(),
              CompressionRules.clean(source),
              player.isOp());
      try {
        put(t);
      } catch (SQLException e) {
        throw new IllegalStateException(e);
      }
    }
    grantVirtual(player.getUniqueId(), t.id(), t.revision(), id);
    return t;
  }

  Circuit purchasePlacement(
      UUID owner, UUID instance, net.monacraft.spellforge.api.CircuitService circuits) {
    var t = templateFor(instance, owner);
    if (t == null || !allowed(t, owner)) throw new IllegalArgumentException("この購入品の使用権がありません");
    var existing =
        circuits.getCircuits(owner).stream()
            .filter(c -> c.nodes().stream().anyMatch(n -> n.fragmentInstanceId().equals(instance)))
            .findFirst();
    if (existing.isPresent()) return existing.get();
    if (database.storedFragments(owner).stream().noneMatch(f -> f.instanceId().equals(instance)))
      throw new IllegalArgumentException("欠片が保管庫にありません。取引状態を更新してください");
    var base = Circuit.empty(owner);
    var node =
        new CircuitNode(UUID.randomUUID(), 0, instance, "CUSTOM_FRAGMENT", 1, Map.of(), 120, 80);
    return new Circuit(
        UUID.nameUUIDFromBytes(
            (owner + ":purchase-edit:" + instance)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8)),
        owner,
        t.name() + " v" + t.revision(),
        0,
        base.schemaVersion(),
        List.of(node),
        List.of(),
        base.createdAt(),
        base.updatedAt());
  }

  String purchaseLocation(
      UUID owner, UUID instance, net.monacraft.spellforge.api.CircuitService circuits) {
    var existing =
        circuits.getCircuits(owner).stream()
            .filter(c -> c.nodes().stream().anyMatch(n -> n.fragmentInstanceId().equals(instance)))
            .findFirst();
    if (existing.isPresent()) return "配置済み: " + existing.get().name();
    return database.storedFragments(owner).stream().anyMatch(f -> f.instanceId().equals(instance))
        ? "欠片保管庫（未配置）"
        : "配送待ち・状態を更新してください";
  }

  void grantVirtual(UUID owner, UUID template, int revision, UUID instance) {
    Template t = Objects.requireNonNull(get(template, revision), "欠片が見つかりません");
    if (!t.author().equals(owner) && !t.policy().equals("AUTHOR_SALE"))
      throw new IllegalArgumentException("販売用の使用権ではありません");
    if (t.operatorOnly() && !t.author().equals(owner)) throw new IllegalArgumentException("OP専用です");
    CompressionRules.requireBody(t.body());
    try (var q = connection.prepareStatement("INSERT OR IGNORE INTO tokens VALUES(?,?,?,?)")) {
      q.setString(1, instance.toString());
      q.setString(2, template.toString());
      q.setInt(3, revision);
      q.setString(4, owner.toString());
      q.executeUpdate();
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
    Template actual = templateFor(instance, owner);
    if (actual == null || !actual.id().equals(template) || actual.revision() != revision)
      throw new IllegalArgumentException("欠片の使用権が一致しません");
    database.grantStoredCustom(owner, instance, "workshop:" + template + ":" + revision);
  }

  void recoverCompressions(UUID owner) {
    try (var q =
        connection.prepareStatement(
            "SELECT template,revision,instance FROM custom_revisions WHERE owner=? AND delivered=0"
                + " LIMIT 256")) {
      q.setString(1, owner.toString());
      var pending = new ArrayList<String[]>();
      try (var r = q.executeQuery()) {
        while (r.next()) pending.add(new String[] {r.getString(1), r.getString(2), r.getString(3)});
      }
      for (var row : pending) {
        grantVirtual(
            owner, UUID.fromString(row[0]), Integer.parseInt(row[1]), UUID.fromString(row[2]));
        revisionDelivered(UUID.fromString(row[2]));
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
    // Compression tokens use the template UUID; paid purchase tokens use their order UUID.
    try (var q =
        connection.prepareStatement(
            "SELECT template,revision,instance FROM tokens WHERE owner=? AND instance=template")) {
      q.setString(1, owner.toString());
      try (var r = q.executeQuery()) {
        while (r.next())
          database.grantStoredCustom(
              owner,
              UUID.fromString(r.getString(3)),
              "workshop:" + r.getString(1) + ":" + r.getInt(2));
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  double originalMana(Template t) {
    var r = costCompiler.compile(t.body(), t.operatorOnly() || t.approvedMana());
    return r.valid() ? r.spell().manaCost() : 0;
  }

  String saleReason(Template t) {
    if (t == null) return "欠片が見つかりません";
    if (t.operatorOnly() || operatorOnly(t.body())) return "OP専用欠片または通常の実行負荷上限を超える回路を含むため出品できません";
    if (!t.policy().equals("AUTHOR_SALE")) return "販売用に圧縮した自作欠片を選んでください";
    if (!costCompiler.compile(t.body()).valid() || !info(t).valid())
      return "内部回路の構成または通常の負荷上限を確認してください";
    return "";
  }

  net.monacraft.spellforge.model.CustomFragmentInfo info(Template t) {
    return infoCache.computeIfAbsent(
        new Reference(t.id(), t.revision()),
        ref ->
            net.monacraft.spellforge.model.CustomFragmentInfo.from(
                t.name(),
                t.description(),
                t.revision(),
                t.body(),
                costCompiler.compile(t.body(), t.operatorOnly() || t.approvedMana()),
                t.approvedMana()));
  }

  Map<String, net.monacraft.spellforge.model.CustomFragmentInfo> infos(
      UUID owner, Set<UUID> instances) {
    var result = new LinkedHashMap<String, net.monacraft.spellforge.model.CustomFragmentInfo>();
    for (var id : instances) {
      var t = templateFor(id, owner);
      if (t != null && allowed(t, owner)) result.put(id.toString(), info(t));
    }
    return result;
  }

  void refreshItem(Player player, UUID instance, ItemStack item) {
    var t = templateFor(instance, player.getUniqueId());
    if (t == null) return;
    var meta = item.getItemMeta();
    var lines = new ArrayList<net.kyori.adventure.text.Component>();
    lines.add(net.kyori.adventure.text.Component.text("作者 " + t.author() + " / " + t.policy()));
    for (String line : info(t).lines())
      if (!line.isBlank()) lines.add(net.kyori.adventure.text.Component.text(line));
    meta.displayName(net.kyori.adventure.text.Component.text(t.name() + " v" + t.revision()));
    meta.lore(lines);
    item.setItemMeta(meta);
  }

  int migrateManaApprovals(java.util.function.Predicate<UUID> operatorAuthor) throws SQLException {
    try (var q = connection.createStatement()) {
      q.execute(
          "CREATE TABLE IF NOT EXISTS custom_migrations(id TEXT PRIMARY KEY,applied_at INTEGER)");
      try (var r =
          q.executeQuery("SELECT 1 FROM custom_migrations WHERE id='approved-mana-alpha44'")) {
        if (r.next()) return 0;
      }
    }
    var updates = new ArrayList<Template>();
    try (var q = connection.createStatement();
        var r = q.executeQuery("SELECT json FROM templates")) {
      while (r.next()) {
        var t = gson.fromJson(r.getString(1), Template.class);
        if (!t.operatorOnly()
            || operatorOnly(t.body())
            || !operatorAuthor.test(t.author())
            || t.body().nodes().stream()
                .noneMatch(n -> n.parameters().containsKey("operator_mana_cost"))
            || !costCompiler.compile(t.body()).valid()) continue;
        boolean compression;
        try (var token =
            connection.prepareStatement(
                "SELECT 1 FROM tokens WHERE template=? AND instance=template AND owner=?")) {
          token.setString(1, t.id().toString());
          token.setString(2, t.author().toString());
          try (var row = token.executeQuery()) {
            compression = row.next();
          }
        }
        updates.add(
            new Template(
                t.id(),
                t.revision(),
                t.author(),
                t.name(),
                t.description(),
                t.icon(),
                compression && t.policy().equals("PRIVATE") ? "AUTHOR_SALE" : t.policy(),
                t.visible(),
                t.editable(),
                t.copyable(),
                t.generation(),
                false,
                t.dependencies(),
                t.body(),
                true));
      }
    }
    if (!updates.isEmpty()) {
      String backup = "custom-fragments-before-alpha44-" + System.currentTimeMillis() + ".sqlite";
      try (var q = connection.createStatement()) {
        q.execute(
            "VACUUM INTO '"
                + databaseDirectory().resolve(backup).toString().replace("'", "''")
                + "'");
      }
    }
    connection.setAutoCommit(false);
    try {
      for (var t : updates)
        try (var q =
            connection.prepareStatement("UPDATE templates SET json=? WHERE id=? AND revision=?")) {
          q.setString(1, gson.toJson(t));
          q.setString(2, t.id().toString());
          q.setInt(3, t.revision());
          q.executeUpdate();
        }
      try (var q =
          connection.prepareStatement(
              "INSERT INTO custom_migrations VALUES('approved-mana-alpha44',?)")) {
        q.setLong(1, System.currentTimeMillis());
        q.executeUpdate();
      }
      connection.commit();
      infoCache.clear();
    } catch (SQLException | RuntimeException failure) {
      connection.rollback();
      throw failure;
    } finally {
      connection.setAutoCommit(true);
    }
    return updates.size();
  }

  private java.nio.file.Path databaseDirectory() throws SQLException {
    return java.nio.file.Path.of(
            connection.getMetaData().getURL().substring("jdbc:sqlite:".length()))
        .toAbsolutePath()
        .getParent();
  }

  @Override
  public void close() throws SQLException {
    connection.close();
  }
}
