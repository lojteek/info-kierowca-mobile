"""Public aggregates only. Never serialize Firestore documents."""
import argparse
import json
from collections import Counter, defaultdict
from datetime import datetime, timedelta
from pathlib import Path
from statistics import mean
from zoneinfo import ZoneInfo

ROOT = Path(__file__).resolve().parents[1]
WARSAW = ZoneInfo("Europe/Warsaw")
CATALOG = json.loads((ROOT / "app/src/main/assets/word_centers.json").read_text())
NAMES = {c["id"]: c["name"] for c in CATALOG}


def summarize(events, end):
    """Last 7/30 calendar days, excluding end. Handles both mobile timestamps."""
    start = end - timedelta(days=30)
    days = [0] * 30
    heat = {n: [[0]*24 for _ in range(7)] for n in (7, 30)}
    counts = {n: Counter() for n in heat}
    gains = {n: [] for n in heat}
    waits = {n: [] for n in heat}
    for event in events:
        ts, center = event.get("ts"), event.get("wordId")
        if type(center) is not int or center not in NAMES:
            continue
        if type(ts) not in (int, float) or not start.timestamp()*1000 <= ts < end.timestamp()*1000:
            continue
        moment = datetime.fromtimestamp(ts / 1000, WARSAW)
        day = (moment.date() - start.date()).days
        caught = event.get("type") == "caught"
        if caught:
            days[day] += 1
        for n in heat:
            if day < 30 - n:
                continue
            if caught:
                heat[n][moment.weekday()][moment.hour] += 1
                counts[n][center] += 1
                gain = event.get("gain")
                if type(gain) is int and 0 < gain <= 3650:
                    gains[n].append(gain)
            if event.get("type") == "first_alert":
                wait = event.get("waitSeconds")
                if type(wait) is int and 0 <= wait <= 366*86400:
                    waits[n].append(wait)
    return {n: dict(days=days[-n:], heat=heat[n], hours=list(map(sum, zip(*heat[n]))),
                    gain=round(mean(gains[n]), 1) if gains[n] else None,
                    wait=round(mean(waits[n])/60) if waits[n] else None,
                    centers=len(counts[n]), top=counts[n].most_common(5)) for n in heat}


def read_events(start, now):
    from google.cloud import firestore
    from google.cloud.firestore_v1.base_query import FieldFilter
    query = firestore.Client().collection("stats_events").select(["ts", "type", "wordId", "gain", "waitSeconds"])
    for op, bound in ((">=", start), ("<", now)):
        query = query.where(filter=FieldFilter("ts", op, int(bound.timestamp() * 1000)))
    for doc in query.stream():
        yield doc.to_dict()


def generate(empty=False):
    now = datetime.now(WARSAW)
    end = now.replace(hour=0, minute=0, second=0, microsecond=0) + timedelta(days=1)
    groups = defaultdict(list)
    if not empty:
        for event in read_events(end - timedelta(days=30), now):
            center = event.get("wordId")
            if type(center) is int and center in NAMES and event.get("type") in ("caught", "first_alert"):
                groups[center].append(event)
    events = [item for group in groups.values() for item in group]
    data = dict(through=None if empty else now.date().isoformat(),
                asOf=None if empty else now.isoformat(timespec="minutes"),
                periods=summarize(events, end) if events else {},
                local={key: summarize(group, end) for key, group in groups.items()})
    file = ROOT / "docs/stats.js"
    file.write_text("window.radarStats = " + json.dumps(data, separators=(",", ":")) + ";\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--empty", action="store_true", help="Build empty state without Firestore")
    generate(parser.parse_args().empty)
