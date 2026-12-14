import json
import unittest
from datetime import datetime, timedelta

from public_stats import WARSAW, summarize


class PublicStatsTests(unittest.TestCase):
    # The last Sunday of October has two 02:00 hours in Warsaw.
    end = datetime(2026, 10, 26, tzinfo=WARSAW)

    def event(self, days=1, **fields):
        instant = self.end - timedelta(days=days)
        return {"ts": int(instant.timestamp()*1000), "wordId": 26, "type": "caught",
                "uid": "secret", "email": "private", **fields}

    def test_first_alert_and_gain(self):
        events = [self.event(gain=5), self.event(gain=11), self.event(gain=-4),
                  self.event(type="first_alert", waitSeconds=900)]
        week = summarize(events, self.end)[7]
        self.assertEqual(week["gain"], 8)
        self.assertEqual(week["wait"], 15)
        self.assertEqual(sum(sum(row) for row in week["heat"]), 3)

    def test_calendar_boundaries(self):
        results = summarize([self.event(d) for d in (31, 30, 8, 7, 1, 0)], self.end)
        self.assertEqual(sum(results[7]["days"]), 2)
        self.assertEqual(results[7]["hours"][0], 2)
        self.assertEqual(results[30]["top"], [(26, 4)])
        self.assertEqual(results[30]["centers"], 1)

    def test_dst_and_repeated_detections(self):
        clock = datetime(2026, 10, 25, 2, 15, tzinfo=WARSAW)
        events = [self.event(ts=clock.replace(fold=i).timestamp()*1000 + 0.5) for i in [0, 1]]
        self.assertEqual(summarize(events, self.end)[7]["hours"][2], 2)

    def test_excludes_invalid_and_personal_data(self):
        results = summarize([self.event(), self.event(type="monitoring_on"), self.event(ts="bad"),
                             self.event(wordId=[]), self.event(wordId=999999)], self.end)
        self.assertEqual(results[7]["top"], [(26, 1)])
        self.assertNotIn("secret", json.dumps(results))
        self.assertNotIn("private", json.dumps(results))

    def test_empty_and_populated(self):
        for result in (summarize([], self.end), summarize([self.event()], self.end)):
            for n in (7, 30):
                self.assertEqual(len(result[n]["days"]), n)
                self.assertEqual(sum(result[n]["days"]), sum(result[n]["hours"]))
