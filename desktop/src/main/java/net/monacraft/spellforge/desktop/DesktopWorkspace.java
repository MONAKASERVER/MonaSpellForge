package net.monacraft.spellforge.desktop;

import static net.monacraft.spellforge.desktop.DesktopMain.JSON;

import java.awt.*;
import java.awt.datatransfer.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.event.*;
import net.monacraft.spellforge.catalog.*;
import net.monacraft.spellforge.desktop.DesktopProtocol.*;
import net.monacraft.spellforge.model.SpellModel.*;

/**
 * Exactly two auxiliary windows, sharing a single authoritative editor snapshot. All UI state is
 * EDT-only.
 */
final class DesktopWorkspace {
  static {
    for (String family :
        List.of("Label", "Button", "TextField", "TextArea", "List", "ToolTip", "ComboBox"))
      UIManager.put(family + ".font", new Font("Dialog", Font.PLAIN, 14));
  }

  private static final FragmentCatalog CATALOG = FragmentCatalog.defaults();
  static final Color BG = new Color(20, 30, 36),
      PANEL = new Color(32, 45, 54),
      INK = new Color(226, 235, 234),
      ACCENT = new Color(104, 202, 174),
      GOLD = new Color(228, 186, 105);
  final JFrame graphFrame = new JFrame("MonaSpellForge — 回路"),
      toolsFrame = new JFrame("MonaSpellForge — 欠片と設定");
  final Canvas canvas = new Canvas();
  final JTextField name = new JTextField(), search = new JTextField();
  final JLabel status = label("Minecraftで回路を開いてください"), detail = label("ノードを選択してください");
  final DefaultListModel<OwnedFragment> paletteModel = new DefaultListModel<>();
  final JList<OwnedFragment> palette = new JList<>(paletteModel);
  final JTextArea issues = new JTextArea();
  final JPanel fields = new JPanel(new GridLayout(0, 2, 6, 6));
  final Map<String, JTextField> parameters = new LinkedHashMap<>();
  final Consumer<Packet> send;
  final Runnable closed;
  final Path prefs;
  List<Rectangle> screens;
  List<Rectangle> defaults;
  final Rectangle gameBounds;
  final javax.swing.Timer persist;
  Snapshot state;
  UUID selected, pending;
  String error = "";
  boolean disposed;
  final java.util.List<JButton> editButtons = new ArrayList<>();

  DesktopWorkspace(Path prefs, Rectangle game, Consumer<Packet> send, Runnable closed) {
    this.gameBounds = new Rectangle(game);
    this.prefs = prefs;
    this.send = send;
    this.closed = closed;
    fields.setBackground(PANEL);
    for (JTextField f : List.of(name, search)) {
      f.setBackground(PANEL);
      f.setForeground(INK);
      f.setCaretColor(ACCENT);
      f.setBorder(
          BorderFactory.createCompoundBorder(
              BorderFactory.createLineBorder(new Color(73, 95, 106)),
              BorderFactory.createEmptyBorder(7, 8, 7, 8)));
    }

    updateDisplays();
    persist = new javax.swing.Timer(600, e -> saveBounds());
    persist.setRepeats(false);
    buildGraph();
    buildTools();
    restore();
    for (JFrame f : List.of(graphFrame, toolsFrame)) {
      f.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
      f.setMinimumSize(new Dimension(300, 260));
      f.addWindowListener(
          new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
              saveBounds();
              f.setVisible(false);
              if (!graphFrame.isVisible() && !toolsFrame.isVisible()) shutdown();
            }
          });
      f.addComponentListener(
          new ComponentAdapter() {
            @Override
            public void componentMoved(ComponentEvent e) {
              persist.restart();
            }

            @Override
            public void componentResized(ComponentEvent e) {
              persist.restart();
            }
          });
    }
  }

  static JLabel label(String text) {
    JLabel l = new JLabel(text);
    l.putClientProperty("html.disable", true);
    l.setForeground(INK);
    return l;
  }

  static JPanel panel(LayoutManager l) {
    JPanel p = new JPanel(l);
    p.setBackground(BG);
    p.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
    return p;
  }

  JButton button(String text, Runnable action, boolean edit) {
    JButton b = new JButton(text);
    b.putClientProperty("html.disable", true);
    b.setBackground(PANEL);
    b.setForeground(INK);
    b.setFocusPainted(false);
    b.setBorder(
        BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(new Color(73, 95, 106)),
            BorderFactory.createEmptyBorder(7, 9, 7, 9)));
    b.addActionListener(e -> {
      try {
        action.run();
      } catch (Exception ex) {
        error = Objects.toString(ex.getMessage(), "操作できませんでした");
        refreshStatus();
      }
    });
    if (edit) editButtons.add(b);
    return b;
  }

  void buildGraph() {
    JPanel root = panel(new BorderLayout(0, 8)), top = panel(new BorderLayout(8, 8));
    name.setToolTipText("魔術名（1～64文字）。命名または保存で反映");
    top.add(name, BorderLayout.CENTER);
    name.addActionListener(e -> {
      try {
        edit(named());
      } catch (Exception ex) {
        error = ex.getMessage();
        refreshStatus();
      }
    });
    JPanel actions = panel(new GridLayout(2, 4, 6, 6));
    actions.add(button("命名", () -> edit(named()), true));
    actions.add(button("保存", () -> command("save", named(), null), true));
    actions.add(button("検証", () -> command("validate", null, null), true));
    actions.add(button("元に戻す", () -> command("undo", null, null), true));
    actions.add(button("やり直す", () -> command("redo", null, null), true));
    actions.add(button("全体へ", canvas::fit, false));
    actions.add(
        button(
            "欠片・設定",
            () -> {
              toolsFrame.setVisible(true);
              toolsFrame.toFront();
            },
            false));
    actions.add(button("ゲームへ", () -> command("game", null, null), false));
    top.add(actions, BorderLayout.SOUTH);
    root.add(top, BorderLayout.NORTH);
    root.add(canvas, BorderLayout.CENTER);
    JPanel bottom = panel(new BorderLayout());
    bottom.add(status, BorderLayout.CENTER);
    bottom.add(label("ポートをクリックして接続 ／ 右クリックで配線解除 ／ ホイール拡大 ／ 中ボタン移動"), BorderLayout.SOUTH);
    root.add(bottom, BorderLayout.SOUTH);
    graphFrame.setContentPane(root);
    canvas.setTransferHandler(
        new TransferHandler() {
          @Override
          public boolean canImport(TransferSupport s) {
            return s.isDataFlavorSupported(DataFlavor.stringFlavor) && editable();
          }

          @Override
          public boolean importData(TransferSupport s) {
            try {
              OwnedFragment f =
                  JSON.fromJson(
                      (String) s.getTransferable().getTransferData(DataFlavor.stringFlavor),
                      OwnedFragment.class);
              Point p = s.getDropLocation().getDropPoint();
              add(f, canvas.world(p));
              return true;
            } catch (Exception e) {
              error = e.getMessage();
              refreshStatus();
              return false;
            }
          }
        });
    bind(root, "control Z", "undo");
    bind(root, "control Y", "redo");
    bind(root, "control S", "save");
  }

  void bind(JComponent c, String key, String action) {
    c.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
        .put(KeyStroke.getKeyStroke(key), action);
    c.getActionMap()
        .put(
            action,
            new AbstractAction() {
              public void actionPerformed(ActionEvent e) {
                command(action, action.equals("save") ? named() : null, null);
              }
            });
  }

  void buildTools() {
    JPanel root = panel(new BorderLayout(0, 8));
    JPanel head = panel(new BorderLayout(4, 6));
    head.add(label("欠片を検索して回路へドラッグ"), BorderLayout.NORTH);
    head.add(search, BorderLayout.CENTER);
    JPanel links = panel(new FlowLayout(FlowLayout.LEFT, 4, 0));
    links.add(
        button(
            "回路を表示",
            () -> {
              graphFrame.setVisible(true);
              graphFrame.toFront();
            },
            false));
    links.add(button("画面へ自動配置", this::resetBounds, false));
    head.add(links, BorderLayout.SOUTH);
    root.add(head, BorderLayout.NORTH);
    palette.setBackground(PANEL);
    palette.setForeground(INK);
    palette.setFixedCellHeight(42);
    palette.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    palette.setCellRenderer((list, f, i, sel, focus) -> {
      var d = CATALOG.get(f.fragmentId());
      JLabel l =
          label(
              displayName(f)
                  + "  Lv."
                  + f.level()
                  + "  / "
                  + (d == null
                      ? ""
                      : FragmentPresentation.categoryName(d.category()) + " · " + d.rarity()));
      l.setOpaque(true);
      l.setBackground(sel ? new Color(52, 88, 86) : PANEL);
      l.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
      return l;
    });
    palette.setDragEnabled(true);
    palette.setTransferHandler(
        new TransferHandler() {
          @Override
          protected Transferable createTransferable(JComponent c) {
            return new StringSelection(JSON.toJson(palette.getSelectedValue()));
          }

          @Override
          public int getSourceActions(JComponent c) {
            return COPY;
          }
        });
    search
        .getDocument()
        .addDocumentListener(
            new DocumentListener() {
              public void insertUpdate(DocumentEvent e) {
                refreshPalette();
              }

              public void removeUpdate(DocumentEvent e) {
                refreshPalette();
              }

              public void changedUpdate(DocumentEvent e) {
                refreshPalette();
              }
            });
    JPanel upper = panel(new BorderLayout(0, 6));
    upper.add(new JScrollPane(palette), BorderLayout.CENTER);
    upper.add(
        button(
            "選択した欠片を回路へ追加",
            () -> {
              OwnedFragment f = palette.getSelectedValue();
              if (f != null)
                add(
                    f,
                    new Point2D.Double(
                        1 + state.circuit().nodes().size() % 4 * 1.8,
                        1 + state.circuit().nodes().size() / 4 * 1.5));
            },
            true),
        BorderLayout.SOUTH);
    JPanel inspector = panel(new BorderLayout(0, 8));
    inspector.add(detail, BorderLayout.NORTH);
    inspector.add(new JScrollPane(fields), BorderLayout.CENTER);
    JPanel apply = panel(new FlowLayout(FlowLayout.LEFT));
    apply.add(button("設定を反映", this::applyParameters, true));
    apply.add(
        button(
            "欠片を収納",
            () -> {
              if (selected != null) command("stow", null, selected);
            },
            true));
    inspector.add(apply, BorderLayout.SOUTH);
    JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, upper, inspector);
    upper.setMinimumSize(new Dimension(200, 170));
    inspector.setMinimumSize(new Dimension(200, 230));
    split.setResizeWeight(.55);
    split.setBorder(null);
    issues.setEditable(false);
    issues.setBackground(BG);
    issues.setForeground(GOLD);
    issues.setLineWrap(true);
    issues.setWrapStyleWord(true);
    issues.setRows(4);
    issues.setMinimumSize(new Dimension(150, 90));
    JSplitPane all = new JSplitPane(JSplitPane.VERTICAL_SPLIT, split, new JScrollPane(issues));
    all.setResizeWeight(.82);
    root.add(all, BorderLayout.CENTER);
    toolsFrame.setContentPane(root);
  }

  void show() {
    graphFrame.setVisible(true);
    toolsFrame.setVisible(true);
    SwingUtilities.invokeLater(canvas::fit);
  }

  void receive(Packet p) {
    if (disposed) return;
    switch (p.type()) {
      case "state" -> {
        Snapshot next = JSON.fromJson(p.payload(), Snapshot.class);
        boolean changed = state == null || !state.circuit().equals(next.circuit());
        boolean paletteChanged =
            state == null
                || !state.palette().equals(next.palette())
                || !state.customNames().equals(next.customNames());
        UUID previous = state == null ? null : state.circuit().circuitId();
        state = next;
        if (changed) {
          refreshPalette();
          if (!name.hasFocus() || !Objects.equals(previous, next.circuit().circuitId()))
            name.setText(next.circuit().name());
          canvas.drag = null;
          canvas.preview = null;
          if (selected != null && node(selected) == null) selected = null;
          refreshInspector();
          if (!Objects.equals(previous, next.circuit().circuitId())) canvas.fit();
        }
        if (paletteChanged) refreshPalette();
        issues.setText(
            next.issues().stream()
                .limit(50)
                .map(i -> i.message() + " " + Objects.toString(i.suggestion(), ""))
                .reduce("", (a, b) -> a + b + "\n"));
        refreshStatus();
        canvas.repaint();
      }
      case "ack", "error" -> {
        if (Objects.equals(p.id(), pending)) pending = null;
        error = p.type().equals("error") ? p.payload() : "";
        refreshStatus();
      }
      case "focus" -> {
        show();
        graphFrame.toFront();
      }
      case "close" -> shutdown();
      default -> {}
    }
  }

  boolean editable() {
    return state != null && pending == null && !state.busy();
  }

  void command(String action, Circuit candidate, UUID node) {
    if (state == null) return;
    if (!action.equals("game") && !editable()) return;
    UUID id = UUID.randomUUID();
    if (!action.equals("game")) pending = id;
    send.accept(
        new Packet(
            "command", id, JSON.toJson(new Command(state.version(), action, candidate, node))));
    refreshStatus();
  }

  void edit(Circuit c) {
    if (!editable()) return;
    DesktopEdits.validate(state.circuit(), c, state.palette(), state.operator());
    command("edit", c, null);
  }

  Circuit named() {
    if (state == null) throw new IllegalStateException("回路が未取得です");
    Circuit c = state.circuit();
    return new Circuit(
        c.circuitId(),
        c.ownerId(),
        name.getText().strip(),
        c.revision(),
        c.schemaVersion(),
        c.nodes(),
        c.edges(),
        c.createdAt(),
        c.updatedAt());
  }

  String displayName(OwnedFragment f) {
    return state != null && state.customNames().containsKey(f.instanceId().toString())
        ? state.customNames().get(f.instanceId().toString())
        : FragmentPresentation.get(f.fragmentId()).plainName();
  }

  void refreshPalette() {
    if (state == null) return;
    String q = search.getText().toLowerCase(Locale.ROOT);
    paletteModel.clear();
    Set<String> grouped = new HashSet<>();
    for (OwnedFragment f : state.palette()) {
      var d = CATALOG.get(f.fragmentId());
      if (d == null) continue;
      boolean used =
          state.circuit().nodes().stream()
              .anyMatch(n -> n.fragmentInstanceId().equals(f.instanceId()));
      if (used && (!state.operator() || f.fragmentId().equals("CUSTOM_FRAGMENT"))) continue;
      String group =
          f.fragmentId()
              + ":"
              + f.level()
              + (f.fragmentId().equals("CUSTOM_FRAGMENT") ? ":" + f.instanceId() : "");
      if (!grouped.add(group)) continue;
      if ((displayName(f)
              + " "
              + FragmentPresentation.get(f.fragmentId()).searchText(d.category())
              + " "
              + d.rarity())
          .toLowerCase(Locale.ROOT)
          .contains(q)) paletteModel.addElement(f);
    }
  }

  void add(OwnedFragment f, Point2D p) {
    if (!editable()) return;
    if (state.palette().stream().noneMatch(f::equals))
      throw new IllegalArgumentException("所持欠片ではありません");
    Circuit c = state.circuit();
    int limit = state.operator() ? 2048 : 25, slot = 0;
    Set<Integer> used = new HashSet<>();
    c.nodes().forEach(n -> used.add(n.slotIndex()));
    while (used.contains(slot)) slot++;
    if (slot >= limit) throw new IllegalArgumentException("ノード数の上限です");
    boolean virtual = state.operator() && !f.fragmentId().equals("CUSTOM_FRAGMENT");
    if (!virtual && c.nodes().stream().anyMatch(n -> n.fragmentInstanceId().equals(f.instanceId())))
      throw new IllegalArgumentException("配置済みです");
    CircuitNode n =
        new CircuitNode(
            UUID.randomUUID(),
            slot,
            virtual ? UUID.randomUUID() : f.instanceId(),
            f.fragmentId(),
            f.level(),
            Map.of(),
            clamp(p.getX()),
            clamp(p.getY()));
    List<CircuitNode> list = new ArrayList<>(c.nodes());
    list.add(n);
    selected = n.nodeId();
    edit(c.withContent(list, c.edges()));
  }

  static double clamp(double n) {
    return Math.max(-64, Math.min(68, n));
  }

  CircuitNode node(UUID id) {
    return state == null
        ? null
        : state.circuit().nodes().stream()
            .filter(n -> n.nodeId().equals(id))
            .findFirst()
            .orElse(null);
  }

  void select(UUID id) {
    selected = id;
    refreshInspector();
    canvas.repaint();
  }

  void refreshInspector() {
    parameters.clear();
    fields.removeAll();
    CircuitNode n = node(selected);
    if (n == null) {
      detail.setText("ノードを選択してください");
    } else {
      detail.setText(FragmentPresentation.get(n.fragmentId()).plainName() + " / Lv." + n.level());
      Set<String> keys = new LinkedHashSet<>(ExpansionParameters.keys(n.fragmentId()));
      keys.addAll(n.parameters().keySet());
      if (state.operator()) keys.add("operator_mana_cost");
      for (String key : keys) {
        if (!state.operator() && key.startsWith("operator_")) continue;
        fields.add(label(key.equals("operator_mana_cost") ? "消費魔力 0～8192" : key));
        JTextField field = new JTextField(n.parameters().getOrDefault(key, ""));
        field.setBackground(BG);
        field.setForeground(INK);
        field.setCaretColor(ACCENT);
        field.setBorder(
            BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(73, 95, 106)),
                BorderFactory.createEmptyBorder(5, 5, 5, 5)));
        field.setToolTipText(key);
        parameters.put(key, field);
        fields.add(field);
      }
    }
    fields.revalidate();
    fields.repaint();
  }

  void applyParameters() {
    CircuitNode n = node(selected);
    if (n == null) return;
    Map<String, String> values = new HashMap<>(n.parameters());
    parameters.forEach((key, f) -> {
      if (f.getText().isBlank()) values.remove(key);
      else values.put(key, f.getText().strip());
    });
    if (values.containsKey("operator_mana_cost")) {
      int mana = Integer.parseInt(values.get("operator_mana_cost"));
      if (mana < 0 || mana > 8192) throw new IllegalArgumentException("魔力は0～8192です");
    }
    Circuit c = state.circuit();
    edit(
        c.withContent(
            c.nodes().stream()
                .map(v ->
                    v.nodeId().equals(n.nodeId())
                        ? new CircuitNode(
                            v.nodeId(),
                            v.slotIndex(),
                            v.fragmentInstanceId(),
                            v.fragmentId(),
                            v.level(),
                            values,
                            v.uiX(),
                            v.uiY())
                        : v)
                .toList(),
            c.edges()));
  }

  void refreshStatus() {
    boolean enabled = editable();
    editButtons.forEach(b -> b.setEnabled(enabled));
    status.setText(
        !error.isEmpty()
            ? error
            : state == null
                ? "Minecraftで回路を開いてください"
                : (state.dirty() ? "● 未保存  " : "保存済み  ")
                    + (pending != null ? "ゲームへ反映中…" : state.status()));
    status.setForeground(error.isEmpty() ? ACCENT : GOLD);
  }

  void restore() {
    try {
      Rectangle[] saved = JSON.fromJson(Files.readString(prefs), Rectangle[].class);
      graphFrame.setBounds(DisplayLayout.restore(saved[0], defaults.get(0), screens));
      toolsFrame.setBounds(DisplayLayout.restore(saved[1], defaults.get(1), screens));
    } catch (Exception e) {
      resetBounds();
    }
  }

  void updateDisplays() {
    screens =
        Arrays.stream(GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices())
            .map(d -> {
              GraphicsConfiguration c = d.getDefaultConfiguration();
              Rectangle r = new Rectangle(c.getBounds());
              Insets i = Toolkit.getDefaultToolkit().getScreenInsets(c);
              return new Rectangle(
                  r.x + i.left,
                  r.y + i.top,
                  r.width - i.left - i.right,
                  r.height - i.top - i.bottom);
            })
            .toList();
    defaults = DisplayLayout.arrange(screens, gameBounds);
  }

  void resetBounds() {
    updateDisplays();
    graphFrame.setExtendedState(Frame.NORMAL);
    toolsFrame.setExtendedState(Frame.NORMAL);
    graphFrame.setBounds(defaults.get(0));
    toolsFrame.setBounds(defaults.get(1));
  }

  void saveBounds() {
    if (disposed) return;
    try {
      Files.createDirectories(prefs.toAbsolutePath().getParent());
      Path temp = prefs.resolveSibling(prefs.getFileName() + ".tmp");
      Files.writeString(
          temp, JSON.toJson(new Rectangle[] {graphFrame.getBounds(), toolsFrame.getBounds()}));
      Files.move(temp, prefs, StandardCopyOption.REPLACE_EXISTING);
    } catch (IOException ignored) {
    }
  }

  void shutdown() {
    if (disposed) return;
    saveBounds();
    disposed = true;
    persist.stop();
    graphFrame.dispose();
    toolsFrame.dispose();
    closed.run();
  }

  record Port(UUID node, String id, Direction direction, PortType type, Point2D point) {}

  final class Canvas extends JPanel {
    double zoom = .8, panX = 60, panY = 50;
    Point last;
    CircuitNode drag;
    Point2D preview;
    Port wire;

    Canvas() {
      setBackground(BG);
      setPreferredSize(new Dimension(800, 600));
      setFocusable(true);
      MouseAdapter mouse =
          new MouseAdapter() {
            @Override
            public void mouseWheelMoved(MouseWheelEvent e) {
              Point2D before = world(e.getPoint());
              zoom =
                  Math.max(.2, Math.min(2.0, zoom * Math.pow(1.12, -e.getPreciseWheelRotation())));
              panX = e.getX() - before.getX() * 150 * zoom;
              panY = e.getY() - before.getY() * 150 * zoom;
              repaint();
            }

            @Override
            public void mousePressed(MouseEvent e) {
              requestFocusInWindow();
              last = e.getPoint();
              if (state == null) return;
              if (SwingUtilities.isMiddleMouseButton(e)) return;
              Point2D at = world(e.getPoint());
              Port hit = portAt(at);
              if (SwingUtilities.isRightMouseButton(e)) {
                wire = null;
                if (hit != null && editable()) {
                  Circuit c = state.circuit();
                  edit(
                      c.withContent(
                          c.nodes(),
                          c.edges().stream()
                              .filter(edge ->
                                  !(hit.direction() == Direction.OUTPUT
                                      ? edge.sourceNodeId().equals(hit.node())
                                          && edge.sourcePortId().equals(hit.id())
                                      : edge.targetNodeId().equals(hit.node())
                                          && edge.targetPortId().equals(hit.id())))
                              .toList()));
                }
                repaint();
                return;
              }
              if (hit != null) {
                if (wire == null) {
                  wire = hit;
                  repaint();
                } else {
                  Port a = wire, b = hit;
                  wire = null;
                  try {
                    connect(a, b);
                  } catch (Exception ex) {
                    error = ex.getMessage();
                    refreshStatus();
                  }
                }
                return;
              }
              wire = null;
              drag = null;
              for (CircuitNode n : state.circuit().nodes().reversed())
                if (bounds(n).contains(at)) {
                  select(n.nodeId());
                  if (editable()) drag = n;
                  break;
                }
              if (drag == null) select(null);
            }

            @Override
            public void mouseDragged(MouseEvent e) {
              if (last == null) return;
              if ((e.getModifiersEx() & InputEvent.BUTTON2_DOWN_MASK) != 0) {
                panX += e.getX() - last.x;
                panY += e.getY() - last.y;
              } else if (drag != null) {
                Point2D at = world(e.getPoint()), old = world(last);
                preview =
                    new Point2D.Double(
                        clamp(
                            (preview == null ? drag.uiX() : preview.getX())
                                + at.getX()
                                - old.getX()),
                        clamp(
                            (preview == null ? drag.uiY() : preview.getY())
                                + at.getY()
                                - old.getY()));
              }
              last = e.getPoint();
              repaint();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
              if (drag != null && preview != null && editable()) {
                CircuitNode n = drag;
                Point2D p = preview;
                Circuit c = state.circuit();
                try {
                  edit(
                      c.withContent(
                          c.nodes().stream()
                              .map(v ->
                                  v.nodeId().equals(n.nodeId())
                                      ? new CircuitNode(
                                          v.nodeId(),
                                          v.slotIndex(),
                                          v.fragmentInstanceId(),
                                          v.fragmentId(),
                                          v.level(),
                                          v.parameters(),
                                          p.getX(),
                                          p.getY())
                                      : v)
                              .toList(),
                          c.edges()));
                } catch (Exception ex) {
                  error = ex.getMessage();
                  refreshStatus();
                }
              }
              drag = null;
              preview = null;
              last = null;
              repaint();
            }
          };
      addMouseListener(mouse);
      addMouseMotionListener(mouse);
      addMouseWheelListener(mouse);
    }

    Point2D world(Point p) {
      return new Point2D.Double((p.x - panX) / (150 * zoom), (p.y - panY) / (150 * zoom));
    }

    Rectangle2D bounds(CircuitNode n) {
      double x = n.uiX(), y = n.uiY();
      if (drag != null && n.nodeId().equals(drag.nodeId()) && preview != null) {
        x = preview.getX();
        y = preview.getY();
      }
      var d = CATALOG.get(n.fragmentId());
      long in = d.ports().stream().filter(p -> p.direction() == Direction.INPUT).count(),
          out = d.ports().size() - in;
      return new Rectangle2D.Double(x, y, 1.5, Math.max(.75, .4 + Math.max(in, out) * .19));
    }

    List<Port> ports() {
      List<Port> list = new ArrayList<>();
      if (state == null) return list;
      for (CircuitNode n : state.circuit().nodes()) {
        Rectangle2D r = bounds(n);
        int in = 0, out = 0;
        for (var p : CATALOG.get(n.fragmentId()).ports()) {
          boolean input = p.direction() == Direction.INPUT;
          int row = input ? in++ : out++;
          list.add(
              new Port(
                  n.nodeId(),
                  p.id(),
                  p.direction(),
                  p.type(),
                  new Point2D.Double(input ? r.getX() : r.getMaxX(), r.getY() + .4 + row * .19)));
        }
      }
      return list;
    }

    Port portAt(Point2D point) {
      return ports().stream()
          .filter(p -> p.point().distance(point) < .07 / zoom)
          .findFirst()
          .orElse(null);
    }

    void connect(Port a, Port b) {
      if (!editable()) return;
      if (a.direction() == Direction.INPUT) {
        Port t = a;
        a = b;
        b = t;
      }
      if (a.direction() != Direction.OUTPUT
          || b.direction() != Direction.INPUT
          || a.type() != b.type()) throw new IllegalArgumentException("同じ型の出力・入力を選んでください");
      Circuit c = state.circuit();
      List<CircuitEdge> edges = new ArrayList<>(c.edges());
      edges.add(new CircuitEdge(UUID.randomUUID(), a.node(), a.id(), b.node(), b.id()));
      edit(c.withContent(c.nodes(), edges));
    }

    void fit() {
      if (state == null || getWidth() < 10) return;
      Rectangle2D area = null;
      for (CircuitNode n : state.circuit().nodes()) {
        if (area == null) area = bounds(n);
        else area.add(bounds(n));
      }
      if (area == null) {
        zoom = .8;
        panX = 60;
        panY = 50;
      } else {
        zoom = Math.max(.2, Math.min(1, (getWidth() - 100) / (area.getWidth() * 150)));
        zoom = Math.min(zoom, Math.max(.2, (getHeight() - 100) / (area.getHeight() * 150)));
        panX = getWidth() / 2.0 - area.getCenterX() * 150 * zoom;
        panY = getHeight() / 2.0 - area.getCenterY() * 150 * zoom;
      }
      repaint();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
      super.paintComponent(graphics);
      Graphics2D g = (Graphics2D) graphics.create();
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      if (state == null) {
        g.setColor(INK);
        g.drawString("Minecraftで魔術を開くと、ここに回路が表示されます", 30, 50);
        g.dispose();
        return;
      }
      g.translate(panX, panY);
      g.scale(150 * zoom, 150 * zoom);
      g.setStroke(new BasicStroke(.015f));
      List<Port> ports = ports();
      for (CircuitEdge e : state.circuit().edges()) {
        Port
            a =
                ports.stream()
                    .filter(
                        p -> p.node().equals(e.sourceNodeId()) && p.id().equals(e.sourcePortId()))
                    .findFirst()
                    .orElse(null),
            b =
                ports.stream()
                    .filter(
                        p -> p.node().equals(e.targetNodeId()) && p.id().equals(e.targetPortId()))
                    .findFirst()
                    .orElse(null);
        if (a == null || b == null) continue;
        g.setColor(color(a.type()));
        g.draw(
            new CubicCurve2D.Double(
                a.point().getX(),
                a.point().getY(),
                a.point().getX() + .5,
                a.point().getY(),
                b.point().getX() - .5,
                b.point().getY(),
                b.point().getX(),
                b.point().getY()));
      }
      g.setFont(new Font("Dialog", Font.PLAIN, 14).deriveFont(.09f));
      for (CircuitNode n : state.circuit().nodes()) {
        Rectangle2D r = bounds(n);
        g.setColor(PANEL);
        g.fill(r);
        g.setColor(n.nodeId().equals(selected) ? GOLD : new Color(74, 94, 104));
        g.draw(r);
        g.setColor(INK);
        String text = FragmentPresentation.get(n.fragmentId()).plainName();
        while (text.length() > 1
            && g.getFont().getStringBounds(text, g.getFontRenderContext()).getWidth() > 1.36)
          text = text.substring(0, text.length() - 2) + "…";
        g.drawString(text, (float) r.getX() + .06f, (float) r.getY() + .15f);
        g.setColor(ACCENT);
        g.drawString(
            n.fragmentId() + "  Lv." + n.level(), (float) r.getX() + .06f, (float) r.getY() + .29f);
      }
      g.setFont(new Font("Dialog", Font.PLAIN, 11).deriveFont(.065f));
      for (Port p : ports) {
        g.setColor(color(p.type()));
        double x = p.point().getX(), y = p.point().getY();
        g.fill(new Ellipse2D.Double(x - .035, y - .035, .07, .07));
        if (wire != null && wire.equals(p)) {
          g.setColor(GOLD);
          g.draw(new Ellipse2D.Double(x - .065, y - .065, .13, .13));
        }
        String t = p.id() + " · " + p.type();
        float textX =
            (float)
                (p.direction() == Direction.INPUT
                    ? x + .07
                    : x
                        - .07
                        - g.getFont().getStringBounds(t, g.getFontRenderContext()).getWidth());
        g.drawString(t, textX, (float) y + .025f);
      }
      g.dispose();
    }

    Color color(PortType t) {
      return switch (t) {
        case EXEC -> GOLD;
        case ENTITY -> new Color(112, 188, 243);
        case LOCATION -> new Color(127, 211, 178);
        case ELEMENT -> new Color(233, 140, 124);
        case NUMBER -> new Color(183, 161, 233);
        case BOOLEAN -> new Color(205, 207, 132);
        case PROJECTILE -> new Color(224, 160, 211);
      };
    }
  }
}
