// Retrying the trigger is safe. Only delete the profile and analytics for the
// deleted UID. Sales records and anonymous slot observations are separate.
async function eraseAnalytics(db, uid) {
  if (typeof uid !== "string" || !uid || uid.includes("/")) throw new Error("Missing Firebase UID");
  const events = db.collection("stats_events").where("uid", "==", uid).limit(400);
  for (;;) {
    const page = await events.get();
    if (page.empty) break;
    const batch = db.batch();
    for (const event of page.docs) batch.delete(event.ref);
    await batch.commit();
  }
  await db.collection("stats_users").doc(uid).delete();
}

module.exports = { eraseAnalytics };
