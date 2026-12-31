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

  @Test
  void finiteStockSellsOutWithoutChargingAnotherBuyerAndCanRestock() throws Exception {
    var m = new Money();
    try (var e = new FragmentMarket(temp.resolve("m"), m, new Goods())) {
      var request = UUID.randomUUID();
      var l = e.list(request, author, template, 1, 55, 1);
      var purchase = UUID.randomUUID();
      assertEquals("COMPLETE", e.buy(purchase, buyer, l.id(), 55).state());
      assertEquals(0, e.listing(l.id()).stock());
      e.buy(purchase, buyer, l.id(), 55);
      e.list(request, author, template, 1, 55, 1);
      assertEquals(0, e.listing(l.id()).stock());
      assertThrows(
          IllegalArgumentException.class,
          () -> e.buy(UUID.randomUUID(), UUID.randomUUID(), l.id(), 55));
      assertEquals(1, m.debits);
      e.stock(UUID.randomUUID(), l.id(), author, 1024);
      e.buy(UUID.randomUUID(), UUID.randomUUID(), l.id(), 55);
      assertEquals(1023, e.listing(l.id()).stock());
    }
  }

  @Test
  void unlimitedAndZeroStockAndIdempotentStockUpdates() throws Exception {
    var m = new Money();
    try (var e = new FragmentMarket(temp.resolve("m"), m, new Goods())) {
      var l = e.list(UUID.randomUUID(), author, template, 1, 55, 0);
      assertThrows(
          IllegalArgumentException.class, () -> e.buy(UUID.randomUUID(), buyer, l.id(), 55));
      assertEquals(0, m.debits);
      var req = UUID.randomUUID();
      e.stock(req, l.id(), author, 2);
      e.buy(UUID.randomUUID(), buyer, l.id(), 55);
      e.stock(req, l.id(), author, 2);
      assertEquals(1, e.listing(l.id()).stock());
      assertThrows(IllegalArgumentException.class, () -> e.stock(req, l.id(), author, -1));
      assertThrows(
          IllegalArgumentException.class, () -> e.stock(UUID.randomUUID(), l.id(), buyer, 1024));
      e.stock(UUID.randomUUID(), l.id(), author, -1);
      for (int i = 0; i < 10; i++) e.buy(UUID.randomUUID(), UUID.randomUUID(), l.id(), 55);
      assertEquals(-1, e.listing(l.id()).stock());
    }
  }

  @Test
  void failedAndDuplicatePurchasesRestoreFiniteStockExactlyOnce() throws Exception {
    var m = new Money();
    m.fail = true;
    try (var e = new FragmentMarket(temp.resolve("m"), m, new Goods())) {
      var l = e.list(UUID.randomUUID(), author, template, 1, 55, 2);
      var req = UUID.randomUUID();
      e.buy(req, buyer, l.id(), 55);
      assertEquals(2, e.listing(l.id()).stock());
      e.buy(req, buyer, l.id(), 55);
      assertEquals(2, e.listing(l.id()).stock());
      m.fail = false;
      e.buy(UUID.randomUUID(), buyer, l.id(), 55);
      assertThrows(
          IllegalArgumentException.class, () -> e.buy(UUID.randomUUID(), buyer, l.id(), 55));
      assertEquals(1, e.listing(l.id()).stock());
      assertEquals(2, m.debits);
    }
  }

  @Test
  void reviewReservationSurvivesRestartAndUnpaidResolutionRestoresOnce() throws Exception {
    var m = new Money();
    m.unknown = true;
    var path = temp.resolve("m");
    UUID listing, req = UUID.randomUUID();
    try (var e = new FragmentMarket(path, m, new Goods())) {
      listing = e.list(UUID.randomUUID(), author, template, 1, 55, 1).id();
      e.buy(req, buyer, listing, 55);
      assertEquals(0, e.listing(listing).stock());
      assertThrows(
          IllegalArgumentException.class, () -> e.stock(UUID.randomUUID(), listing, author, -1));
    }
    try (var e = new FragmentMarket(path, m, new Goods())) {
      assertEquals(0, e.listing(listing).stock());
      e.resolve(req, false, false);
      assertEquals(1, e.listing(listing).stock());
      assertThrows(IllegalArgumentException.class, () -> e.resolve(req, false, false));
      assertEquals(1, e.listing(listing).stock());
      e.stock(UUID.randomUUID(), listing, author, 1024);
    }
  }

  @Test
  void pendingDeliveryKeepsStockReservedUntilRecovered() throws Exception {
    var m = new Money();
    var g = new Goods();
    g.full = true;
    try (var e = new FragmentMarket(temp.resolve("m"), m, g)) {
      var l = e.list(UUID.randomUUID(), author, template, 1, 55, 1);
      assertEquals("DEBITED", e.buy(UUID.randomUUID(), buyer, l.id(), 55).state());
      assertEquals(0, e.listing(l.id()).stock());
      assertThrows(
          IllegalArgumentException.class, () -> e.stock(UUID.randomUUID(), l.id(), author, 1));
      g.full = false;
      e.recover(buyer);
      e.recover(buyer);
      assertEquals(0, e.listing(l.id()).stock());
      assertEquals(1, m.debits);
      e.stock(UUID.randomUUID(), l.id(), author, -1);
    }
  }

  @Test
  void legacyListingsMigrateToUnlimitedAndMigrationCanReopen() throws Exception {
    var path = temp.resolve("legacy");
    var id = UUID.randomUUID();
    try (var db = java.sql.DriverManager.getConnection("jdbc:sqlite:" + path);
        var s = db.createStatement()) {
      s.execute(
          "CREATE TABLE listings(id TEXT PRIMARY KEY,seller TEXT NOT NULL,template TEXT NOT"
              + " NULL,revision INTEGER NOT NULL,cents INTEGER NOT NULL,active INTEGER NOT"
              + " NULL,created INTEGER NOT NULL)");
      s.execute(
          "INSERT INTO listings VALUES('" + id + "','" + author + "','" + template + "',1,55,1,0)");
    }
    for (int i = 0; i < 2; i++)
      try (var e = new FragmentMarket(path, new Money(), new Goods())) {
        assertEquals(-1, e.listing(id).stock());
        assertEquals(55, e.listing(id).cents());
      }
  }

  @Test
  void stockInputIsStrictlyBounded() {
    assertEquals(-1, FragmentMarket.stock("-1"));
    assertEquals(0, FragmentMarket.stock("0"));
    assertEquals(1024, FragmentMarket.stock("1024"));
    for (String value : List.of("-2", "1025", "1.0", "1e2", "", "01", " 2", "2147483648"))
      assertThrows(IllegalArgumentException.class, () -> FragmentMarket.stock(value));
  }

  @Test
  void retirementBlocksNewCommerceAndOldRequestReplayWithoutCharging() throws Exception {
    var m = new Money();
    var g = new Goods();
    var path = temp.resolve("retired");
    UUID listingId, purchaseId = UUID.randomUUID();
    try (var e = new FragmentMarket(path, m, g)) {
      var listing = e.list(UUID.randomUUID(), author, template, 1, 12345, 10);
      listingId = listing.id();
      assertEquals("COMPLETE", e.buy(purchaseId, buyer, listingId, 12345).state());
      e.retire();
      e.retire();
      assertFalse(e.listing(listingId).active());
      assertEquals(9, e.listing(listingId).stock());
      assertTrue(e.listings(0).isEmpty());
      for (var operation :
          List.<org.junit.jupiter.api.function.Executable>of(
              () -> e.list(UUID.randomUUID(), author, template, 1, 12345),
              () -> e.stock(UUID.randomUUID(), listingId, author, 10),
              () -> e.buy(UUID.randomUUID(), UUID.randomUUID(), listingId, 12345),
              () -> e.buy(purchaseId, buyer, listingId, 12345))) {
        assertEquals(
            FragmentMarket.RETIRED_MESSAGE,
            assertThrows(IllegalArgumentException.class, operation).getMessage());
      }
      assertEquals(1, m.debits);
      assertEquals(1, g.grants.size());
      assertEquals(12345, e.balance(author));
    }
    try (var e = new FragmentMarket(path, m, g)) {
      e.retire();
      assertFalse(e.listing(listingId).active());
      assertEquals(1, e.purchases(buyer, 0).size());
      assertEquals("COMPLETE", e.order(purchaseId).state());
      var withdrawal = UUID.randomUUID();
      assertEquals("PAID", e.withdraw(withdrawal, author).state());
      e.withdraw(withdrawal, author);
      assertEquals(0, e.balance(author));
      assertEquals(1, m.deposits);
      assertEquals(1, m.debits);
    }
  }

  @Test
  void retirementStillDeliversAlreadyPaidOrdersExactlyOnce() throws Exception {
    var m = new Money();
    var g = new Goods();
    g.full = true;
    try (var e = new FragmentMarket(temp.resolve("pending-retirement"), m, g)) {
      var listing = e.list(UUID.randomUUID(), author, template, 1, 5500);
      var order = e.buy(UUID.randomUUID(), buyer, listing.id(), 5500);
      assertEquals("DEBITED", order.state());
      e.retire();
      e.recover(buyer);
      assertEquals("DEBITED", e.order(order.id()).state());
      g.full = false;
      e.recover(buyer);
      e.recover(buyer);
      assertEquals("COMPLETE", e.order(order.id()).state());
      assertEquals(1, g.grants.size());
      assertEquals(1, m.debits);
      assertEquals(5500, e.balance(author));
      assertFalse(e.listing(listing.id()).active());
    }
  }

  @Test
  void retirementDoesNotRetryUnknownPaymentsOrPayouts() throws Exception {
    var m = new Money();
    m.unknown = true;
    try (var e = new FragmentMarket(temp.resolve("review-retirement"), m, new Goods())) {
      var listing = e.list(UUID.randomUUID(), author, template, 1, 6700);
      var order = e.buy(UUID.randomUUID(), buyer, listing.id(), 6700);
      e.retire();
      e.recover(buyer);
      assertEquals("REVIEW", e.order(order.id()).state());
      assertEquals(1, m.debits);
      assertEquals(0, e.balance(author));
      e.resolve(order.id(), true, false);
      assertEquals("COMPLETE", e.order(order.id()).state());
      m.depositUnknown = true;
      var id = UUID.randomUUID();
      assertEquals("REVIEW", e.withdraw(id, author).state());
      e.retire();
      e.withdraw(id, author);
      assertEquals(1, m.deposits);
      assertEquals(1, m.debits);
    }
  }
}
