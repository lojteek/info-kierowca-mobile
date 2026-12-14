const test = require("node:test");
const assert = require("node:assert/strict");
const { eraseAnalytics } = require("./accountCleanup");

test("Reject a missing account identifier before touching Firestore", async () => {
  await assert.rejects(eraseAnalytics(null, ""), /Firebase UID/);
});

test("Delete all pages of one account and tolerate a retried deletion", async () => {
  const events = new Map(Array.from({ length: 805 }, (_, i) => [i, i === 804 ? "other" : "test"]));
  const users = new Set(["test", "other"]);
  const db = {
    collection(name) {
      if (name === "stats_users") return { doc: (uid) => ({ delete: () => users.delete(uid) }) };
      assert.equal(name, "stats_events");
      return {
        where(field, op, uid) {
          assert.deepEqual([field, op, uid], ["uid", "==", "test"]);
          return {
            limit(n) {
              assert.ok(n > 0 && n <= 500);
              return {
                get() {
                  const docs = [...events].filter(([, owner]) => owner === uid)
                    .slice(0, n).map(([ref]) => ({ ref }));
                  return { docs, empty: !docs.length };
                },
              };
            },
          };
        },
      };
    },
    batch() {
      const queued = [];
      return {
        delete: (ref) => queued.push(ref),
        commit: () => queued.forEach((ref) => events.delete(ref)),
      };
    },
  };
  await eraseAnalytics(db, "test");
  await eraseAnalytics(db, "test");
  assert.deepEqual([...users], ["other"]);
  assert.deepEqual([...events], [[804, "other"]]);
});
