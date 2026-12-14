const { test } = require("node:test");
const assert = require("node:assert/strict");
const { authorized, sale } = require("./sales");
const event = {
  type: "NON_RENEWING_PURCHASE",
  product_id: "prawkoradar_14_dni",
  currency: "PLN",
  price_in_purchased_currency: 9.99,
  purchased_at_ms: 1000,
  transaction_id: "abc",
  event_timestamp_ms: 3021,
  app_user_id: "id",
  store: "PLAY_STORE",
  environment: "PRODUCTION",
};
test("Authorization requires a configured secret", () => {
  assert.equal(authorized("", ""), false);
  assert.equal(authorized("wrong", "Bearer abc"), false);
  assert.equal(authorized("Bearer abc", "Bearer abc"), true);
});
test("Production sales only, duplicate deliveries overwrite the same document", () => {
  assert.equal(sale({ ...event, environment: "SANDBOX" }), null);
  assert.equal(sale({ ...event, type: "TEST" }), null);
  assert.equal(sale({ ...event, product_id: "other" }), null);
  assert.equal(sale(event).key, sale({ ...event, id: "retry" }).key);
  assert.equal(sale(event).data.amount, 9.99);
});
test("Refunds use a distinct key, date, and negative amount", () => {
  const refund = sale({ ...event, type: "CANCELLATION" });
  assert.notEqual(sale(event).key, refund.key);
  assert.equal(refund.data.amount, -9.99);
  assert.equal(refund.data.ts, 3021);
  assert.throws(() => sale({ ...event, price_in_purchased_currency: null }));
});
