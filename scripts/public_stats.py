"""Generate public website data. Never serialize Firestore documents."""
import argparse
import json
from collections import Counter
from datetime import datetime, timedelta
from pathlib import Path
from zoneinfo import ZoneInfo

ROOT = Path(__file__).resolve().parents[1]
WARSAW = ZoneInfo("Europe/Warsaw")
CATALOG = json.loads((ROOT / "app/src/main/assets/word_centers.json").read_text())
NAMES = {c["id"]: c["name"] for c in CATALOG}


def summarize(events, end):
    """Last 30 complete calendar days. Android writes integer ms, iOS doubles."""
    start = end - timedelta(days=30)
    days = [0] * 30
    hours = {n: [0] * 24 for n in (7, 30)}
    counts = {n: Counter() for n in hours}
    for event in events:
        ts, center = event.get("ts"), event.get("wordId")
        if event.get("type") != "caught" or type(center) is not int or center not in NAMES:
            continue
        if type(ts) not in (int, float) or not start.timestamp()*1000 <= ts < end.timestamp()*1000:
            continue
        moment = datetime.fromtimestamp(ts / 1000, WARSAW)
        day = (moment.date() - start.date()).days
        days[day] += 1
        for n in hours:
            if day >= 30 - n:
                hours[n][moment.hour] += 1
                counts[n][center] += 1

    return {n: dict(days=days[-n:], hours=hours[n], centers=len(counts[n]),
                    top=counts[n].most_common(3)) for n in hours}


def read_events(end):
    from google.cloud import firestore
    from google.cloud.firestore_v1.base_query import FieldFilter
    query = firestore.Client().collection("stats_events").select(["ts", "type", "wordId"])
    for op, bound in ((">=", end - timedelta(days=30)), ("<", end)):
        query = query.where(filter=FieldFilter("ts", op, int(bound.timestamp() * 1000)))
    for doc in query.stream():
        yield doc.to_dict()


def example():
    # Fixed, synthetic values for preview only.
    days = [32, 54, 41, 63, 21, 14, 23, 42, 38, 51, 52, 48, 23, 8, 24,
            35, 57, 48, 65, 16, 11, 40, 64, 46, 67, 51, 83, 60, 16, 12]
    weights = [0, 0, 0, 0, 0, 1, 2, 5, 9, 12, 14, 10, 7, 10, 8, 9, 5, 3, 2, 3, 1, 1, 1, 0]
    result = {}
    for n in (7, 30):
        total = sum(days[-n:])
        hours = [total * v // sum(weights) for v in weights]
        hours[10] += total - sum(hours)
        result[n] = dict(days=days[-n:], hours=hours, centers=32 if n == 7 else 57,
                         top=[(26, 48), (21, 39), (43, 33)] if n == 7 else [(21, 131), (26, 120), (16, 102)])
    return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--demo", action="store_true", help="Use synthetic data without Firebase")
    args = parser.parse_args()
    end = datetime.now(WARSAW).replace(hour=0, minute=0, second=0, microsecond=0)
    data = dict(names=NAMES, through=None if args.demo else (end.date() - timedelta(days=1)).isoformat(),
                periods=example() if args.demo else summarize(read_events(end), end))
    (ROOT / "docs/stats.js").write_text("window.radarStats = " + json.dumps(data, ensure_ascii=False, indent=2) + ";\n")
