const { onRequest } = require("firebase-functions/v2/https");
const { defineSecret } = require("firebase-functions/params");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore } = require("firebase-admin/firestore");
const { authorized, sale } = require("./sales");
initializeApp();
const authorization = defineSecret("REVENUECAT_WEBHOOK_AUTH");

exports.revenueCatSales = onRequest(
  { region: "europe-west1", secrets: [authorization] },
  async (req, res) => {
    if (req.method !== "POST") return res.sendStatus(405);
    if (!authorized(req.get("authorization"), authorization.value())) return res.sendStatus(401);
    let record;
    try {
      record = sale(req.body?.event);
    } catch {
      return res.sendStatus(400);
    }
    if (record) await getFirestore().collection("stats_sales").doc(record.key).set(record.data);
    res.sendStatus(204);
  },
);

// Firebase Authentication user deletion is a first-generation trigger.
const functions = require("firebase-functions/v1");
const { eraseAnalytics } = require("./accountCleanup");
exports.deleteAccountAnalytics = functions
  .region("europe-west1")
  .runWith({ failurePolicy: true })
  .auth.user()
  .onDelete((user) => eraseAnalytics(getFirestore(), user.uid));
