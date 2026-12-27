package net.monacraft.spellforge.smoke;

import com.google.gson.*;
import java.io.File;
import java.net.*;
import java.sql.Connection;
import java.util.*;
import java.util.function.*;
import net.monacraft.spellforge.api.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.java.JavaPlugin;

/** Replays real Cumulus form responses and Bukkit inputs; does not emulate a Switch renderer. */
public final class BedrockControlsSmoke {
  public static final class Transport {
    Object form;
    int sends;

    public boolean isFloodgatePlayer(UUID id) {
      return true;
    }

    public boolean sendForm(UUID id, Object value) {
      form = value;
      sends++;
      return true;
    }
  }

  interface Step {
    void run() throws Exception;
  }

  static Object call(Object o, String name, Object... args) throws Exception {
    return CompressedStatsSmoke.call(o, name, args);
  }

  static Object field(Object o, String name) throws Exception {
    return CompressedStatsSmoke.field(o, name);
  }

  static Object nativeCall(Object o, String name, Object... args) throws Exception {
    var m =
        Class.forName("net.monacraft.spellforge.paper.BedrockFormCodec")
            .getDeclaredMethod("call", Object.class, String.class, Object[].class);
    m.setAccessible(true);
    return m.invoke(null, o, name, args);
  }

  static Object make(String name, int count, Object... args) throws Exception {
    for (var c : Class.forName("net.monacraft.spellforge.paper." + name).getDeclaredConstructors())
      if (c.getParameterCount() == count) {
        c.setAccessible(true);
        return c.newInstance(args);
      }
    throw new IllegalStateException(name);
  }

  static void check(boolean ok, String text) {
    if (!ok) throw new IllegalStateException(text);
    Bukkit.getLogger().info("BEDROCK_CONTROLS_PASS " + text);
  }

  static void later(JavaPlugin test, long ticks, Step step) {
    Bukkit.getScheduler()
        .runTaskLater(
            test,
            () -> {
              try {
                step.run();
              } catch (Throwable e) {
                test.getLogger().log(java.util.logging.Level.SEVERE, "BEDROCK_CONTROLS_FAILED", e);
                Bukkit.shutdown();
              }
            },
            ticks);
  }

  static void answer(Object definitions, Object form, String raw) throws Exception {
    nativeCall(nativeCall(definitions, "definitionFor", form), "handleFormResponse", form, raw);
  }

  static JsonObject json(Object definitions, Object form) throws Exception {
    return JsonParser.parseString(
            (String)
                nativeCall(
                    nativeCall(nativeCall(definitions, "definitionFor", form), "codec"),
                    "jsonData",
                    form))
        .getAsJsonObject();
  }

  static long casts(Object db, UUID id) throws Exception {
    return ActiveSpellsSmoke.casts((Connection) field(db, "connection"), id);
  }

  static void fire(org.bukkit.event.Event event) {
    Bukkit.getPluginManager().callEvent(event);
  }

  static void swing(Player p) {
    fire(new PlayerAnimationEvent(p, PlayerAnimationType.ARM_SWING));
  }

  static void run(JavaPlugin test, Player p) {
    later(
        test,
        1,
        () -> {
          check(Bukkit.getIp().equals("127.0.0.1"), "loopback isolation");
          p.setOp(false);
          p.getInventory().clear();
          p.setGameMode(GameMode.SURVIVAL);
          var plugin = Bukkit.getPluginManager().getPlugin("MonaSpellForge");
          var db = field(plugin, "database");
          var spells = field(plugin, "spells");
          var circuits = Bukkit.getServicesManager().load(CircuitService.class);
          var fragments = Bukkit.getServicesManager().load(FragmentService.class);
          for (var old : circuits.getCircuits(p.getUniqueId()))
            circuits.setActive(old.circuitId(), p.getUniqueId(), false);
          var saved = new ArrayList<Circuit>();
          for (int i = 0; i < 32; i++) {
            var result = circuits.save(ActiveSpellsSmoke.body(p.getUniqueId(), "RIGHT_CLICK"), 0);
            check(result.saved(), "normal circuit " + i + " saved");
            saved.add(result.circuit());
          }
          UUID target = saved.get(24).circuitId();
          var sdk =
              new URLClassLoader(
                  new URL[] {new File("bedrock-sdk-runtime.jar").toURI().toURL()},
                  plugin.getClass().getClassLoader());
          var codec = make("BedrockFormCodec", 1, sdk);
          var transport = new Transport();
          var ui =
              make(
                  "BedrockMagicUi",
                  6,
                  plugin,
                  field(plugin, "magicEquipment"),
                  field(plugin, "equipment"),
                  field(plugin, "editor"),
                  transport,
                  codec);
          var editor = make("BedrockCircuitUi", 5, ui, circuits, fragments, db, null);
          call(ui, "editor", editor);
          call(ui, "spells", spells);
          Predicate<Player> nativePlayer = player -> true,
              formOpen =
                  player -> {
                    try {
                      return (boolean) call(ui, "formOpen", player);
                    } catch (Exception e) {
                      throw new RuntimeException(e);
                    }
                  };
          Consumer<Player> selector =
              player -> {
                try {
                  call(ui, "select", player);
                } catch (Exception e) {
                  throw new RuntimeException(e);
                }
              };
          var controls =
              make("BedrockSpellControls", 6, plugin, nativePlayer, formOpen, selector, db, spells);
          call(ui, "controls", controls);
          Bukkit.getPluginManager().registerEvents((Listener) controls, test);
          for (var listener : HandlerList.getRegisteredListeners(plugin))
            if (listener.getListener().getClass().getSimpleName().equals("SpellTriggerListener"))
              call(listener.getListener(), "bedrockControls", controls);
          var definitions =
              nativeCall(
                  Class.forName("org.geysermc.cumulus.form.impl.FormDefinitions", true, sdk),
                  "instance");
          call(ui, "select", p);
          Object first = transport.form;
          var firstJson = json(definitions, first);
          check(
              firstJson.get("title").getAsString().contains("1/4")
                  && firstJson.getAsJsonArray("buttons").size() == 16,
              "native selector contains eight spells, four pages and controls");
          answer(definitions, first, "11");
          later(
              test,
              2,
              () -> {
                Object fourth = transport.form;
                check(
                    json(definitions, fourth).get("title").getAsString().contains("4/4"),
                    "native page button opens fourth page");
                answer(definitions, first, "0");
                answer(definitions, fourth, "0");
                later(
                    test,
                    2,
                    () -> {
                      var selected =
                          ((Optional<?>) call(db, "activeCircuit", p.getUniqueId())).orElseThrow();
                      check(
                          call(selected, "circuitId").equals(target),
                          "fourth page selects circuit 25 rather than first-page circuit");
                      check(
                          (boolean) call(controls, "enabled", p),
                          "selection arms empty-hand controls");
                      check(!(boolean) call(ui, "formOpen", p), "selection closes form gate");
                      check(casts(db, target) == 0, "selection and stale form replies do not cast");
                      later(
                          test,
                          10,
                          () -> {
                            fire(
                                new PlayerInteractEvent(
                                    p,
                                    Action.RIGHT_CLICK_AIR,
                                    null,
                                    null,
                                    null,
                                    EquipmentSlot.HAND));
                            swing(p);
                            later(
                                test,
                                4,
                                () -> {
                                  check(
                                      casts(db, target) == 1, "use plus swing casts exactly once");
                                  later(
                                      test,
                                      7,
                                      () -> {
                                        swing(p);
                                        later(
                                            test,
                                            4,
                                            () -> {
                                              check(
                                                  casts(db, target) == 2,
                                                  "empty-hand swing fallback casts selected spell");
                                              call(controls, "enabled", p, false);
                                              swing(p);
                                              later(
                                                  test,
                                                  4,
                                                  () -> {
                                                    check(
                                                        casts(db, target) == 2,
                                                        "OFF suppresses physical casting");
                                                    call(ui, "castSelected", p);
                                                    check(
                                                        casts(db, target) == 3,
                                                        "explicit form button casts while tap mode"
                                                            + " is OFF");
                                                    call(controls, "enabled", p, true);
                                                    later(
                                                        test,
                                                        10,
                                                        () -> {
                                                          swing(p);
                                                          fire(
                                                              new PlayerInteractEvent(
                                                                  p,
                                                                  Action.LEFT_CLICK_BLOCK,
                                                                  null,
                                                                  p.getWorld()
                                                                      .getBlockAt(
                                                                          p.getLocation()
                                                                              .subtract(0, 1, 0)),
                                                                  org.bukkit.block.BlockFace.UP,
                                                                  EquipmentSlot.HAND));
                                                          later(
                                                              test,
                                                              4,
                                                              () -> {
                                                                check(
                                                                    casts(db, target) == 3,
                                                                    "block-mining packet suppresses"
                                                                        + " deferred swing cast");
                                                                int sent = transport.sends;
                                                                fire(
                                                                    new PlayerToggleSneakEvent(
                                                                        p, true));
                                                                fire(
                                                                    new PlayerToggleSneakEvent(
                                                                        p, false));
                                                                fire(
                                                                    new PlayerToggleSneakEvent(
                                                                        p, true));
                                                                later(
                                                                    test,
                                                                    2,
                                                                    () -> {
                                                                      check(
                                                                          transport.sends
                                                                              == sent + 1,
                                                                          "double sneak opens"
                                                                              + " selector without"
                                                                              + " an item");
                                                                      swing(p);
                                                                      call(controls, "handUse", p);
                                                                      later(
                                                                          test,
                                                                          4,
                                                                          () -> {
                                                                            check(
                                                                                casts(db, target)
                                                                                    == 3,
                                                                                "open native form"
                                                                                    + " blocks"
                                                                                    + " physical"
                                                                                    + " casting");
                                                                            circuits.setActive(
                                                                                saved
                                                                                    .get(0)
                                                                                    .circuitId(),
                                                                                p.getUniqueId(),
                                                                                false);
                                                                            Object stale =
                                                                                transport.form;
                                                                            answer(
                                                                                definitions,
                                                                                stale,
                                                                                "0");
                                                                            later(
                                                                                test,
                                                                                2,
                                                                                () -> {
                                                                                  var active =
                                                                                      ((Optional<?>)
                                                                                              call(
                                                                                                  db,
                                                                                                  "activeCircuit",
                                                                                                  p
                                                                                                      .getUniqueId()))
                                                                                          .orElseThrow();
                                                                                  check(
                                                                                      !call(
                                                                                              active,
                                                                                              "circuitId")
                                                                                          .equals(
                                                                                              saved
                                                                                                  .get(
                                                                                                      0)
                                                                                                  .circuitId()),
                                                                                      "disabled"
                                                                                          + " spell"
                                                                                          + " cannot"
                                                                                          + " be selected"
                                                                                          + " from"
                                                                                          + " an old"
                                                                                          + " form");
                                                                                  check(
                                                                                      json(
                                                                                              definitions,
                                                                                              transport
                                                                                                  .form)
                                                                                          .get(
                                                                                              "title")
                                                                                          .getAsString()
                                                                                          .contains(
                                                                                              "操作できません"),
                                                                                      "stale"
                                                                                          + " selection"
                                                                                          + " returns"
                                                                                          + " a visible"
                                                                                          + " error");
                                                                                  answer(
                                                                                      definitions,
                                                                                      transport
                                                                                          .form,
                                                                                      "null");
                                                                                  later(
                                                                                      test,
                                                                                      10,
                                                                                      () -> {
                                                                                        var item =
                                                                                            fragments
                                                                                                .createItems(
                                                                                                    p,
                                                                                                    "FIRE",
                                                                                                    1,
                                                                                                    1,
                                                                                                    "bedrock-controls-test")
                                                                                                .getFirst();
                                                                                        p.getInventory()
                                                                                            .setItemInMainHand(
                                                                                                item);
                                                                                        for (var
                                                                                            listener :
                                                                                                HandlerList
                                                                                                    .getRegisteredListeners(
                                                                                                        plugin))
                                                                                          if (listener
                                                                                              .getListener()
                                                                                              .getClass()
                                                                                              .getSimpleName()
                                                                                              .equals(
                                                                                                  "FragmentStorageService"))
                                                                                            call(
                                                                                                listener
                                                                                                    .getListener(),
                                                                                                "bedrock",
                                                                                                nativePlayer);
                                                                                        swing(p);
                                                                                        later(
                                                                                            test,
                                                                                            4,
                                                                                            () -> {
                                                                                              check(
                                                                                                  p.getInventory()
                                                                                                      .getItemInMainHand()
                                                                                                      .getType()
                                                                                                      .isAir(),
                                                                                                  "fragment"
                                                                                                      + " tap registration"
                                                                                                      + " still"
                                                                                                      + " consumes"
                                                                                                      + " signed"
                                                                                                      + " held"
                                                                                                      + " fragment");
                                                                                              check(
                                                                                                  casts(
                                                                                                          db,
                                                                                                          target)
                                                                                                      == 3,
                                                                                                  "fragment"
                                                                                                      + " consumption"
                                                                                                      + " cannot"
                                                                                                      + " fall"
                                                                                                      + " through"
                                                                                                      + " into"
                                                                                                      + " an empty-hand"
                                                                                                      + " cast");
                                                                                              call(
                                                                                                  controls,
                                                                                                  "quit",
                                                                                                  new PlayerQuitEvent(
                                                                                                      p,
                                                                                                      net
                                                                                                          .kyori
                                                                                                          .adventure
                                                                                                          .text
                                                                                                          .Component
                                                                                                          .empty(),
                                                                                                      (PlayerQuitEvent
                                                                                                              .QuitReason)
                                                                                                          null));
                                                                                              check(
                                                                                                  (boolean)
                                                                                                      call(
                                                                                                          controls,
                                                                                                          "enabled",
                                                                                                          p),
                                                                                                  "tap preference"
                                                                                                      + " survives"
                                                                                                      + " input-cache"
                                                                                                      + " eviction");
                                                                                              var
                                                                                                  javaOnly =
                                                                                                      make(
                                                                                                          "BedrockSpellControls",
                                                                                                          6,
                                                                                                          plugin,
                                                                                                          (Predicate<
                                                                                                                  Player>)
                                                                                                              (player ->
                                                                                                                  false),
                                                                                                          (Predicate<
                                                                                                                  Player>)
                                                                                                              (player ->
                                                                                                                  false),
                                                                                                          (Consumer<
                                                                                                                  Player>)
                                                                                                              (player -> {
                                                                                                                throw new AssertionError(
                                                                                                                    "Java gesture"
                                                                                                                        + " intercepted");
                                                                                                              }),
                                                                                                          db,
                                                                                                          spells);
                                                                                              check(
                                                                                                  !(boolean)
                                                                                                      call(
                                                                                                          javaOnly,
                                                                                                          "handUse",
                                                                                                          p),
                                                                                                  "Java empty-hand"
                                                                                                      + " use is"
                                                                                                      + " not intercepted");
                                                                                              call(
                                                                                                  javaOnly,
                                                                                                  "close");
                                                                                              call(
                                                                                                  ui,
                                                                                                  "close");
                                                                                              sdk
                                                                                                  .close();
                                                                                              test.getLogger()
                                                                                                  .info(
                                                                                                      "BEDROCK_CONTROLS_COMPLETE");
                                                                                              Bukkit
                                                                                                  .shutdown();
                                                                                            });
                                                                                      });
                                                                                });
                                                                          });
                                                                    });
                                                              });
                                                        });
                                                  });
                                            });
                                      });
                                });
                          });
                    });
              });
        });
  }
}
