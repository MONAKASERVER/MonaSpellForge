package net.monacraft.spellforge.paper;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FragmentMarketTest {
  @TempDir Path temp;
  final UUID author = UUID.randomUUID(), buyer = UUID.randomUUID(), template = UUID.randomUUID();

  class Money implements FragmentMarket.Money {
    int debits, deposits;
    boolean fail, unknown, depositFail, depositUnknown;

    public boolean available() {
      return true;
    }

    public boolean withdraw(UUID p, long c) {
      debits++;
      if (unknown) throw new IllegalStateException();
      return !fail;
    }

    public boolean deposit(UUID p, long c) {
      deposits++;
      if (depositUnknown) throw new IllegalStateException();
      return !depositFail;
    }
  }

  class Goods implements FragmentMarket.Goods {
    Set<UUID> grants = new HashSet<>();
    boolean full;

    public UUID author(UUID t, int r) {
      return t.equals(template) ? author : null;
    }

    public boolean sellable(UUID t, int r) {
      return t.equals(template) && r == 1;
    }

    public void grant(UUID p, UUID t, int r, UUID token) {
      if (full) throw new IllegalStateException();
      grants.add(token);
    }
  }

  @Test
  void successReplayAndNewRequestCannotDoubleChargeOrCredit() throws Exception {
    var m = new Money();
    var g = new Goods();
    try (var e = new FragmentMarket(temp.resolve("m"), m, g)) {
      var l = e.list(UUID.randomUUID(), author, template, 1, 10000);
      UUID request = UUID.randomUUID();
      assertEquals("COMPLETE", e.buy(request, buyer, l.id(), 10000).state());
      e.buy(request, buyer, l.id(), 10000);
      assertThrows(
          IllegalArgumentException.class, () -> e.buy(UUID.randomUUID(), buyer, l.id(), 10000));
      e.recover(buyer);
      assertEquals(1, m.debits);
      assertEquals(1, e.purchases(buyer, 0).size());
      assertTrue(e.purchases(UUID.randomUUID(), 0).isEmpty());
      assertTrue(e.purchases(buyer, 1).isEmpty());
      assertEquals(request, e.purchases(buyer, 0).getFirst().id());
      assertEquals(1, g.grants.size());
      assertEquals(10000, e.balance(author));
      var payout = UUID.randomUUID();
      assertEquals("PAID", e.withdraw(payout, author).state());
      e.withdraw(payout, author);
      assertEquals(1, m.deposits);
      assertEquals(0, e.balance(author));
    }
  }

  @Test
  void resaleSelfBuyAndStalePriceRejectedBeforePayment() throws Exception {
    var m = new Money();
    try (var e = new FragmentMarket(temp.resolve("m"), m, new Goods())) {
      assertThrows(
          IllegalArgumentException.class, () -> e.list(UUID.randomUUID(), buyer, template, 1, 10));
      var l = e.list(UUID.randomUUID(), author, template, 1, 10);
      assertThrows(
          IllegalArgumentException.class, () -> e.buy(UUID.randomUUID(), author, l.id(), 10));
      assertThrows(
          IllegalArgumentException.class, () -> e.buy(UUID.randomUUID(), buyer, l.id(), 11));
      assertThrows(IllegalArgumentException.class, () -> e.cancel(l.id(), buyer));
      e.cancel(l.id(), author);
      assertThrows(
          IllegalArgumentException.class, () -> e.buy(UUID.randomUUID(), buyer, l.id(), 10));
      assertEquals(0, m.debits);
    }
  }

  @Test
  void failedPaymentCanRetryButSameRequestIsIdempotent() throws Exception {
    var m = new Money();
    m.fail = true;
    try (var e = new FragmentMarket(temp.resolve("m"), m, new Goods())) {
      var l = e.list(UUID.randomUUID(), author, template, 1, 10);
      var id = UUID.randomUUID();
      assertEquals("DECLINED", e.buy(id, buyer, l.id(), 10).state());
      m.fail = false;
      e.buy(id, buyer, l.id(), 10);
      assertEquals(1, m.debits);
      assertEquals("COMPLETE", e.buy(UUID.randomUUID(), buyer, l.id(), 10).state());
      assertEquals(2, m.debits);
    }
  }

  @Test
  void unknownWithdrawalRequiresExplicitResolutionEvenAfterRestart() throws Exception {
    var m = new Money();
    m.unknown = true;
    var g = new Goods();
    Path path = temp.resolve("m");
    UUID id = UUID.randomUUID(), listing;
    try (var e = new FragmentMarket(path, m, g)) {
      listing = e.list(UUID.randomUUID(), author, template, 1, 25).id();
      assertEquals("REVIEW", e.buy(id, buyer, listing, 25).state());
    }
    try (var raw = java.sql.DriverManager.getConnection("jdbc:sqlite:" + path);
        var statement = raw.createStatement()) {
      statement.executeUpdate("UPDATE orders SET state='DEBITING'");
    }
    try (var e = new FragmentMarket(path, m, g)) {
      assertEquals("REVIEW", e.order(id).state());
      e.recover(buyer);
      e.buy(id, buyer, listing, 25);
      assertEquals(1, m.debits);
      assertTrue(g.grants.isEmpty());
      e.resolve(id, true, false);
      assertEquals(1, g.grants.size());
      assertEquals(25, e.balance(author));
      assertThrows(IllegalArgumentException.class, () -> e.resolve(id, true, false));
    }
  }

  @Test
  void deliveryRecoveryDoesNotRepeatPaymentAndCreditsOnce() throws Exception {
    var m = new Money();
    var g = new Goods();
    g.full = true;
    Path path = temp.resolve("m");
    try (var e = new FragmentMarket(path, m, g)) {
      var l = e.list(UUID.randomUUID(), author, template, 1, 99);
      assertEquals("DEBITED", e.buy(UUID.randomUUID(), buyer, l.id(), 99).state());
      assertEquals(0, e.balance(author));
    }
    g.full = false;
    try (var e = new FragmentMarket(path, m, g)) {
      e.recover(buyer);
      e.recover(buyer);
      assertEquals(1, m.debits);
      assertEquals(1, g.grants.size());
      assertEquals(99, e.balance(author));
    }
  }

  @Test
  void rejectedPayoutRestoresWalletOnceAndUnknownPayoutRemainsHeld() throws Exception {
    var m = new Money();
    var g = new Goods();
    try (var e = new FragmentMarket(temp.resolve("m"), m, g)) {
      var l = e.list(UUID.randomUUID(), author, template, 1, 55);
      e.buy(UUID.randomUUID(), buyer, l.id(), 55);
      m.depositFail = true;
      var r = UUID.randomUUID();
      assertEquals("FAILED", e.withdraw(r, author).state());
      e.withdraw(r, author);
      assertEquals(55, e.balance(author));
      assertEquals(1, m.deposits);
      m.depositFail = false;
      m.depositUnknown = true;
      var u = UUID.randomUUID();
      assertEquals("REVIEW", e.withdraw(u, author).state());
      assertEquals(0, e.balance(author));
      e.resolve(u, false, true);
      assertEquals(55, e.balance(author));
      assertThrows(IllegalArgumentException.class, () -> e.resolve(u, false, true));
      assertEquals(2, m.deposits);
      assertEquals(2, e.payouts(author).size());
      assertTrue(e.payouts(buyer).isEmpty());
    }
  }

  @Test
  void interruptedPayoutIsHeldForReviewAfterRestart() throws Exception {
    var m = new Money();
    var g = new Goods();
    Path path = temp.resolve("m");
    UUID request = UUID.randomUUID();
    try (var e = new FragmentMarket(path, m, g)) {
      var l = e.list(UUID.randomUUID(), author, template, 1, 100);
      e.buy(UUID.randomUUID(), buyer, l.id(), 100);
      m.depositUnknown = true;
      assertEquals("REVIEW", e.withdraw(request, author).state());
    }
    try (var raw = java.sql.DriverManager.getConnection("jdbc:sqlite:" + path);
        var statement = raw.createStatement()) {
      statement.executeUpdate("UPDATE payouts SET state='PAYING'");
    }
    try (var e = new FragmentMarket(path, m, g)) {
      assertEquals("REVIEW", e.payout(request).state());
      e.withdraw(request, author);
      assertEquals(1, m.deposits);
      assertEquals(0, e.balance(author));
      e.resolve(request, true, true);
      assertEquals("PAID", e.payout(request).state());
      assertEquals(0, e.balance(author));
    }
  }

  @Test
  void decimalPricesAreExactAndBounded() {
    assertEquals(1234, FragmentMarket.price("12.34"));
    for (String value : List.of("0", "-1", "NaN", "1.001", "1e2", "1000000001"))
      assertThrows(IllegalArgumentException.class, () -> FragmentMarket.price(value));
  }
}
