const { createHash, timingSafeEqual } = require("node:crypto");
const hash = (text) => createHash("sha256").update(text).digest();
exports.authorized = (header, expected) =>
  !!expected && !!header && timingSafeEqual(hash(header), hash(expected));

// Only the RevenueCat server can submit sales. Retries reuse the same event document.
exports.sale = (event) => {
  if (
    !event ||
    event.environment !== "PRODUCTION" ||
    !["prawkoradar_14_dni", "prawkoradar_30_dni"].includes(event.product_id) ||
    !["NON_RENEWING_PURCHASE", "CANCELLATION"].includes(event.type)
  )
    return null;
  const refund = event.type === "CANCELLATION";
  const ts = refund ? event.event_timestamp_ms : event.purchased_at_ms;
  if (
    !Number.isSafeInteger(ts) ||
    ts <= 0 ||
    !event.transaction_id ||
    !event.app_user_id ||
    !/^[A-Z]{3}$/.test(event.currency) ||
    !Number.isFinite(event.price_in_purchased_currency)
  )
    throw Error("Invalid RevenueCat event");
  const key = hash(JSON.stringify([event.store, event.transaction_id, refund])).toString("hex");
  return {
    key,
    data: {
      uid: event.app_user_id,
      ts,
      refund,
      currency: event.currency,
      amount: (refund ? -1 : 1) * Math.abs(event.price_in_purchased_currency),
      product: event.product_id,
      store: event.store,
    },
  };
};
