package net.monacraft.spellforge.paper;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.*;
import java.util.*;

/** Persistent settlement journal. Unknown Vault outcomes are held for review, never retried. */
final class FragmentMarket implements AutoCloseable {
  interface Money {
    boolean available();

    boolean withdraw(UUID owner, long cents);

    boolean deposit(UUID owner, long cents);
  }

  interface Goods {
    UUID author(UUID template, int revision);

    boolean sellable(UUID template, int revision);

    void grant(UUID owner, UUID template, int revision, UUID token);
  }

  record Listing(
      UUID id,
      UUID seller,
      UUID template,
      int revision,
      long cents,
      boolean active,
      int stock,
      int initialStock) {}

  record Order(
      UUID id,
      UUID buyer,
      UUID seller,
      UUID template,
      int revision,
      UUID listing,
      long cents,
      String state) {}

  record Payout(UUID id, UUID seller, long cents, String state) {}

  static final long MAX_PRICE = 100_000_000_000L;
  static final String RETIRED_MESSAGE = "魔術ショップは廃止されました。購入済み欠片と旧取引の売上受取は引き続き利用できます";
  private final Connection db;
  private final Money money;
  private final Goods goods;
  private boolean retired;

  FragmentMarket(Path path, Money money, Goods goods) throws SQLException {
    this.money = money;
    this.goods = goods;
    db = DriverManager.getConnection("jdbc:sqlite:" + path);
    try (var s = db.createStatement()) {
      s.execute("PRAGMA journal_mode=WAL");
      s.execute("PRAGMA synchronous=FULL");
      s.execute("PRAGMA busy_timeout=5000");
      s.execute(
          "CREATE TABLE IF NOT EXISTS listings(id TEXT PRIMARY KEY,seller TEXT NOT NULL,template"
              + " TEXT NOT NULL,revision INTEGER NOT NULL,cents INTEGER NOT NULL,active INTEGER NOT"
              + " NULL,created INTEGER NOT NULL)");
      s.execute(
          "CREATE UNIQUE INDEX IF NOT EXISTS listing_active ON listings(template,revision) WHERE"
              + " active=1");
      s.execute(
          "CREATE TABLE IF NOT EXISTS orders(id TEXT PRIMARY KEY,buyer TEXT NOT NULL,seller TEXT"
              + " NOT NULL,template TEXT NOT NULL,revision INTEGER NOT NULL,listing TEXT NOT"
              + " NULL,cents INTEGER NOT NULL,state TEXT NOT NULL,created INTEGER NOT NULL)");
      s.execute("CREATE INDEX IF NOT EXISTS orders_listing_state ON orders(listing,state)");
      s.execute(
          "CREATE TABLE IF NOT EXISTS claims(buyer TEXT,template TEXT,revision INTEGER,order_id"
              + " TEXT UNIQUE,PRIMARY KEY(buyer,template,revision))");
      s.execute(
          "CREATE TABLE IF NOT EXISTS wallets(seller TEXT PRIMARY KEY,cents INTEGER NOT NULL)");
      s.execute(
          "CREATE TABLE IF NOT EXISTS payouts(id TEXT PRIMARY KEY,seller TEXT NOT NULL,cents"
              + " INTEGER NOT NULL,state TEXT NOT NULL,created INTEGER NOT NULL)");
      // Additive migration: legacy listings were unlimited.
      var columns = new HashSet<String>();
      try (var r = s.executeQuery("PRAGMA table_info(listings)")) {
        while (r.next()) columns.add(r.getString("name"));
      }
      if (!columns.contains("stock"))
        s.execute(
            "ALTER TABLE listings ADD COLUMN stock INTEGER NOT NULL DEFAULT -1 CHECK(stock BETWEEN"
                + " -1 AND 1024)");
      if (!columns.contains("initial_stock"))
        s.execute("ALTER TABLE listings ADD COLUMN initial_stock INTEGER NOT NULL DEFAULT -1");
      columns.clear();
      try (var r = s.executeQuery("PRAGMA table_info(orders)")) {
        while (r.next()) columns.add(r.getString("name"));
      }
      if (!columns.contains("reserved"))
        s.execute("ALTER TABLE orders ADD COLUMN reserved INTEGER NOT NULL DEFAULT 0");
      s.execute(
          "CREATE TABLE IF NOT EXISTS stock_requests(id TEXT PRIMARY KEY,listing TEXT NOT"
              + " NULL,seller TEXT NOT NULL,stock INTEGER NOT NULL)");
      s.executeUpdate("UPDATE orders SET state='REVIEW' WHERE state='DEBITING'");
      s.executeUpdate("UPDATE payouts SET state='REVIEW' WHERE state='PAYING'");
    }
  }

  /** Stop new commerce without deleting paid orders, claims, stock history or proceeds. */
  synchronized void retire() {
    try {
      execute("UPDATE listings SET active=0 WHERE active=1");
      retired = true;
    } catch (SQLException e) {
      throw new IllegalStateException("魔術ショップの廃止処理に失敗しました", e);
    }
  }

  private void requireTrading() {
    if (retired) throw new IllegalArgumentException(RETIRED_MESSAGE);
  }

  static long price(String raw) {
    try {
      if (raw == null || !raw.matches("[0-9]{1,10}(?:\\.[0-9]{1,2})?"))
        throw new IllegalArgumentException();
      long n = new BigDecimal(raw).movePointRight(2).longValueExact();
      if (n < 1 || n > MAX_PRICE) throw new IllegalArgumentException();
      return n;
    } catch (RuntimeException e) {
      throw new IllegalArgumentException("価格は0.01～1,000,000,000 MONA、小数2桁までです");
    }
  }

  static String amount(long cents) {
    return BigDecimal.valueOf(cents, 2).toPlainString();
  }

  private int execute(String sql, Object... args) throws SQLException {
    try (var q = db.prepareStatement(sql)) {
      for (int i = 0; i < args.length; i++)
        q.setObject(i + 1, args[i] instanceof UUID ? args[i].toString() : args[i]);
      return q.executeUpdate();
    }
  }

  synchronized Listing listing(UUID id) {
    try (var q = db.prepareStatement("SELECT * FROM listings WHERE id=?")) {
      q.setString(1, id.toString());
      try (var r = q.executeQuery()) {
        return r.next() ? listing(r) : null;
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  private Listing listing(ResultSet r) throws SQLException {
    return new Listing(
        UUID.fromString(r.getString("id")),
        UUID.fromString(r.getString("seller")),
        UUID.fromString(r.getString("template")),
        r.getInt("revision"),
        r.getLong("cents"),
        r.getInt("active") != 0,
        r.getInt("stock"),
        r.getInt("initial_stock"));
  }

  synchronized Listing active(UUID template, int revision) {
    try (var q =
        db.prepareStatement(
            "SELECT * FROM listings WHERE active=1 AND template=? AND revision=?")) {
      q.setString(1, template.toString());
      q.setInt(2, revision);
      try (var r = q.executeQuery()) {
        return r.next() ? listing(r) : null;
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  synchronized List<Listing> listings(int page) {
    try (var q =
        db.prepareStatement(
            "SELECT * FROM listings WHERE active=1 ORDER BY created DESC,id LIMIT 8 OFFSET ?")) {
      q.setInt(1, Math.clamp(page, 0, 100000) * 8);
      try (var r = q.executeQuery()) {
        var a = new ArrayList<Listing>();
        while (r.next()) a.add(listing(r));
        return a;
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  synchronized Listing list(UUID request, UUID seller, UUID template, int revision, long cents) {
    return list(request, seller, template, revision, cents, -1);
  }

  static int stock(String raw) {
    try {
      if (raw == null || !raw.matches("-1|0|[1-9][0-9]{0,3}")) throw new IllegalArgumentException();
      int value = Integer.parseInt(raw);
      if (value < -1 || value > 1024) throw new IllegalArgumentException();
      return value;
    } catch (RuntimeException e) {
      throw new IllegalArgumentException("在庫は-1（無制限）または0～1024の整数を指定してください");
    }
  }

  synchronized Listing list(
      UUID request, UUID seller, UUID template, int revision, long cents, int stock) {
    requireTrading();
    stock(Integer.toString(stock));
    if (cents < 1 || cents > MAX_PRICE) throw new IllegalArgumentException("価格が範囲外です");
    if (!seller.equals(goods.author(template, revision)) || !goods.sellable(template, revision))
      throw new IllegalArgumentException("自作の販売可能な欠片だけ出品できます。購入品は転売できません");
    Listing old = listing(request);
    if (old != null) {
      if (!old.seller.equals(seller)
          || !old.template.equals(template)
          || old.revision != revision
          || old.cents != cents
          || old.initialStock != stock) throw new IllegalArgumentException("要求IDが一致しません");
      return old;
    }
    try {
      execute(
          "INSERT INTO"
              + " listings(id,seller,template,revision,cents,active,created,stock,initial_stock)"
              + " VALUES(?,?,?,?,?,1,?,?,?)",
          request,
          seller,
          template,
          revision,
          cents,
          System.currentTimeMillis(),
          stock,
          stock);
      return listing(request);
    } catch (SQLException e) {
      throw new IllegalArgumentException("この欠片は出品済みです。価格を変える場合は先に取り下げてください");
    }
  }

  synchronized void stock(UUID request, UUID listing, UUID seller, int stock) {
    requireTrading();
    stock(Integer.toString(stock));
    try {
      db.setAutoCommit(false);
      try {
        try (var q = db.prepareStatement("SELECT * FROM stock_requests WHERE id=?")) {
          q.setString(1, request.toString());
          try (var r = q.executeQuery()) {
            if (r.next()) {
              if (!r.getString("listing").equals(listing.toString())
                  || !r.getString("seller").equals(seller.toString())
                  || r.getInt("stock") != stock) throw new IllegalArgumentException("要求IDが一致しません");
              db.commit();
              return;
            }
          }
        }
        if (execute(
                "UPDATE listings SET stock=? WHERE id=? AND seller=? AND active=1 AND NOT EXISTS"
                    + " (SELECT 1 FROM orders WHERE listing=? AND state IN"
                    + " ('DEBITING','DEBITED','REVIEW'))",
                stock,
                listing,
                seller,
                listing)
            != 1) throw new IllegalArgumentException("自分の有効な出品を選んでください。未完了・要確認の決済がある間は在庫を変更できません");
        execute("INSERT INTO stock_requests VALUES(?,?,?,?)", request, listing, seller, stock);
        db.commit();
      } catch (SQLException | RuntimeException e) {
        db.rollback();
        throw e;
      } finally {
        db.setAutoCommit(true);
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  synchronized void cancel(UUID listing, UUID seller) {
    try {
      if (execute("UPDATE listings SET active=0 WHERE id=? AND seller=?", listing, seller) != 1)
        throw new IllegalArgumentException("自分の出品ではありません");
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  synchronized Order order(UUID id) {
    try (var q = db.prepareStatement("SELECT * FROM orders WHERE id=?")) {
      q.setString(1, id.toString());
      try (var r = q.executeQuery()) {
        return r.next() ? order(r) : null;
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  private Order order(ResultSet r) throws SQLException {
    return new Order(
        UUID.fromString(r.getString("id")),
        UUID.fromString(r.getString("buyer")),
        UUID.fromString(r.getString("seller")),
        UUID.fromString(r.getString("template")),
        r.getInt("revision"),
        UUID.fromString(r.getString("listing")),
        r.getLong("cents"),
        r.getString("state"));
  }

  synchronized Order buy(UUID request, UUID buyer, UUID listingId, long expectedCents) {
    requireTrading();
    Order old = order(request);
    if (old != null) {
      if (!old.buyer.equals(buyer) || !old.listing.equals(listingId) || old.cents != expectedCents)
        throw new IllegalArgumentException("要求IDが一致しません");
      return old;
    }
    Listing l = Objects.requireNonNull(listing(listingId), "出品がありません");
    if (!l.active || l.cents != expectedCents)
      throw new IllegalArgumentException("出品・価格が変わりました。更新してください");
    if (l.stock == 0) throw new IllegalArgumentException("在庫切れです");
    if (l.seller.equals(buyer)) throw new IllegalArgumentException("自分の出品は購入できません");
    if (!goods.sellable(l.template, l.revision)
        || !l.seller.equals(goods.author(l.template, l.revision)))
      throw new IllegalArgumentException("この欠片は購入できません");
    if (!money.available()) throw new IllegalArgumentException("VaultのMONA決済サービスが利用できません");
    try {
      db.setAutoCommit(false);
      try {
        if (execute(
                "UPDATE listings SET stock=CASE WHEN stock=-1 THEN -1 ELSE stock-1 END WHERE id=?"
                    + " AND active=1 AND cents=? AND (stock=-1 OR stock>0)",
                l.id,
                expectedCents)
            != 1) throw new IllegalArgumentException("在庫切れ、または出品が変更されました");
        execute("INSERT INTO claims VALUES(?,?,?,?)", buyer, l.template, l.revision, request);
        execute(
            "INSERT INTO"
                + " orders(id,buyer,seller,template,revision,listing,cents,state,created,reserved)"
                + " VALUES(?,?,?,?,?,?,?,'DEBITING',?,?)",
            request,
            buyer,
            l.seller,
            l.template,
            l.revision,
            l.id,
            l.cents,
            System.currentTimeMillis(),
            l.stock == -1 ? 0 : 1);
        db.commit();
      } catch (SQLException | RuntimeException e) {
        db.rollback();
        if (e instanceof IllegalArgumentException a) throw a;
        throw new IllegalArgumentException("同じ欠片は購入済み、または決済処理中です");
      } finally {
        db.setAutoCommit(true);
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
    boolean paid;
    try {
      paid = money.withdraw(buyer, l.cents);
    } catch (RuntimeException unknown) {
      state(request, "REVIEW");
      return order(request);
    }
    if (!paid) {
      decline(request);
      return order(request);
    }
    state(request, "DEBITED");
    deliver(request);
    return order(request);
  }

  private void state(UUID id, String state) {
    try {
      execute("UPDATE orders SET state=? WHERE id=?", state, id);
    } catch (SQLException e) {
      throw new IllegalStateException("決済記録を更新できません。再決済せず運営へ連絡してください", e);
    }
  }

  private void decline(UUID id) {
    try {
      db.setAutoCommit(false);
      try {
        execute(
            "UPDATE listings SET stock=stock+1 WHERE id=(SELECT listing FROM orders WHERE id=? AND"
                + " reserved=1 AND state IN ('DEBITING','REVIEW')) AND stock>=0",
            id);
        execute(
            "UPDATE orders SET state='DECLINED',reserved=0 WHERE id=? AND state IN"
                + " ('DEBITING','REVIEW')",
            id);
        execute("DELETE FROM claims WHERE order_id=?", id);
        db.commit();
      } catch (Exception e) {
        db.rollback();
        throw e;
      } finally {
        db.setAutoCommit(true);
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  private void deliver(UUID id) {
    Order o = order(id);
    if (o == null || !o.state.equals("DEBITED")) return;
    try {
      goods.grant(o.buyer, o.template, o.revision, o.id);
    } catch (RuntimeException pending) {
      return;
    }
    try {
      db.setAutoCommit(false);
      try {
        if (execute("UPDATE orders SET state='COMPLETE' WHERE id=? AND state='DEBITED'", id) == 1) {
          long balance = balance(o.seller);
          Math.addExact(balance, o.cents);
          execute(
              "INSERT INTO wallets VALUES(?,?) ON CONFLICT(seller) DO UPDATE SET"
                  + " cents=cents+excluded.cents",
              o.seller,
              o.cents);
        }
        db.commit();
      } catch (Exception e) {
        db.rollback();
        throw e;
      } finally {
        db.setAutoCommit(true);
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  synchronized void recover(UUID buyer) {
    try (var q = db.prepareStatement("SELECT id FROM orders WHERE buyer=? AND state='DEBITED'")) {
      q.setString(1, buyer.toString());
      var ids = new ArrayList<UUID>();
      try (var r = q.executeQuery()) {
        while (r.next()) ids.add(UUID.fromString(r.getString(1)));
      }
      ids.forEach(this::deliver);
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  synchronized List<Order> purchases(UUID buyer, int page) {
    try (var q =
        db.prepareStatement(
            "SELECT * FROM orders WHERE buyer=? ORDER BY created DESC LIMIT 9 OFFSET ?")) {
      q.setString(1, buyer.toString());
      q.setInt(2, Math.clamp(page, 0, 100000) * 8);
      try (var r = q.executeQuery()) {
        var result = new ArrayList<Order>();
        while (r.next()) result.add(order(r));
        return result;
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  synchronized List<Order> orders(UUID buyer) {
    try (var q =
        db.prepareStatement("SELECT * FROM orders WHERE buyer=? ORDER BY created DESC LIMIT 8")) {
      q.setString(1, buyer.toString());
      try (var r = q.executeQuery()) {
        var a = new ArrayList<Order>();
        while (r.next()) a.add(order(r));
        return a;
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  synchronized long balance(UUID owner) {
    try (var q = db.prepareStatement("SELECT cents FROM wallets WHERE seller=?")) {
      q.setString(1, owner.toString());
      try (var r = q.executeQuery()) {
        return r.next() ? r.getLong(1) : 0;
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  synchronized Payout payout(UUID id) {
    try (var q = db.prepareStatement("SELECT * FROM payouts WHERE id=?")) {
      q.setString(1, id.toString());
      try (var r = q.executeQuery()) {
        return r.next()
            ? new Payout(
                id,
                UUID.fromString(r.getString("seller")),
                r.getLong("cents"),
                r.getString("state"))
            : null;
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  synchronized List<Payout> payouts(UUID seller) {
    try (var q =
        db.prepareStatement("SELECT * FROM payouts WHERE seller=? ORDER BY created DESC LIMIT 8")) {
      q.setString(1, seller.toString());
      try (var r = q.executeQuery()) {
        var a = new ArrayList<Payout>();
        while (r.next())
          a.add(
              new Payout(
                  UUID.fromString(r.getString("id")),
                  seller,
                  r.getLong("cents"),
                  r.getString("state")));
        return a;
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  synchronized Payout withdraw(UUID request, UUID seller) {
    Payout old = payout(request);
    if (old != null) {
      if (!old.seller.equals(seller)) throw new IllegalArgumentException("要求IDが一致しません");
      return old;
    }
    if (!money.available()) throw new IllegalArgumentException("VaultのMONA決済サービスが利用できません");
    long cents = Math.min(MAX_PRICE, balance(seller));
    if (cents <= 0) throw new IllegalArgumentException("受け取れる売上がありません");
    try {
      db.setAutoCommit(false);
      try {
        execute(
            "INSERT INTO payouts VALUES(?,?,?,'PAYING',?)",
            request,
            seller,
            cents,
            System.currentTimeMillis());
        if (execute(
                "UPDATE wallets SET cents=cents-? WHERE seller=? AND cents>=?",
                cents,
                seller,
                cents)
            != 1) throw new IllegalArgumentException("売上が不足しています");
        db.commit();
      } catch (Exception e) {
        db.rollback();
        throw e;
      } finally {
        db.setAutoCommit(true);
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
    boolean paid;
    try {
      paid = money.deposit(seller, cents);
    } catch (RuntimeException unknown) {
      payoutState(request, "REVIEW");
      return payout(request);
    }
    if (paid) payoutState(request, "PAID");
    else restorePayout(request);
    return payout(request);
  }

  private void payoutState(UUID id, String state) {
    try {
      execute("UPDATE payouts SET state=? WHERE id=?", state, id);
    } catch (SQLException e) {
      throw new IllegalStateException("売上受取の記録を確認できません。運営へ連絡してください", e);
    }
  }

  private void restorePayout(UUID id) {
    Payout p = payout(id);
    try {
      db.setAutoCommit(false);
      try {
        if (execute(
                "UPDATE payouts SET state='FAILED' WHERE id=? AND state IN ('PAYING','REVIEW')", id)
            == 1) execute("UPDATE wallets SET cents=cents+? WHERE seller=?", p.cents, p.seller);
        db.commit();
      } catch (Exception e) {
        db.rollback();
        throw e;
      } finally {
        db.setAutoCommit(true);
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  synchronized List<String> review() {
    var a = new ArrayList<String>();
    try (var s = db.createStatement();
        var r =
            s.executeQuery(
                "SELECT id,state,'purchase' AS kind FROM orders WHERE state='REVIEW' UNION ALL"
                    + " SELECT id,state,'payout' AS kind FROM payouts WHERE state='REVIEW' LIMIT"
                    + " 100")) {
      while (r.next()) a.add(r.getString(3) + " " + r.getString(1) + " " + r.getString(2));
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
    return a;
  }

  synchronized void resolve(UUID id, boolean paid, boolean payout) {
    if (payout) {
      Payout p = Objects.requireNonNull(payout(id));
      if (!p.state.equals("REVIEW")) throw new IllegalArgumentException("要確認の受取ではありません");
      if (paid) payoutState(id, "PAID");
      else restorePayout(id);
    } else {
      Order o = Objects.requireNonNull(order(id));
      if (!o.state.equals("REVIEW")) throw new IllegalArgumentException("要確認の購入ではありません");
      if (paid) {
        state(id, "DEBITED");
        deliver(id);
      } else decline(id);
    }
  }

  public void close() throws SQLException {
    db.close();
  }
}
