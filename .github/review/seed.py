#!/usr/bin/env python3
"""Seed data for the review run: relative to today, so it never goes stale.
Mirrors the app's own JSON shape (doyouni_state.json == the web's doyouni.v1)."""
import json, datetime as dt

t = dt.date.today()
d = lambda n: (t + dt.timedelta(days=n)).isoformat()
rem = {"before": [10, 5, 2, 1], "dueTimes": 3, "overTimes": 1}


def debt(i, person, amount, cat, direction, due, payments=None):
    return {"id": i, "person": person, "amount": amount, "cat": cat, "direction": direction,
            "createdAt": d(-60), "dueDate": due, "notes": "", "remind": True, "rem": rem,
            "priority": 0, "payments": payments or [], "increases": []}


st = {"debts": [
    debt("d1", "احمد البقال", 1200, "mobile", "toMe", d(40)),
    debt("d2", "محل الموبايلات", 3000, "mobile", "onMe", d(-30)),
    debt("d3", "علي زكريا", 500, "person", "toMe", d(-45)),
    debt("d4", "محمود", 700, "person", "onMe", d(2)),
    debt("d5", "الخباز", 150, "baker", "onMe", d(20)),
    debt("d6", "شركة النور", 2500, "mobile", "toMe", d(40)),
    debt("d7", "مدرسة النور", 900, "teacher", "toMe", d(-45), [{"amount": 900, "date": d(-20)}]),
], "meta": {"lastNotif": {}}, "settings": {"vlateDays": 7}, "ui": {}}

print(json.dumps(st, ensure_ascii=False))
