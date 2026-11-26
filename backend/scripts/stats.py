r"""Print real usage numbers from Firestore (read-only). Run from backend/:
    venv\Scripts\python.exe scripts\stats.py
Needs keys/service-account.json or FIREBASE_CREDENTIALS_JSON, same as the app.
"""
import json
import os
import statistics
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from config.firebase_config import get_firestore_client  # noqa: E402


def summarize(items):
    real = [i for i in items if not i.get("placeholder")]
    checked = [i for i in real if i.get("status") not in (None, "processing", "error")]
    timed = [i for i in checked if isinstance(i.get("pipeline_ms"), int)]
    hits = [i["pipeline_ms"] for i in timed if i.get("cache_hit")]
    misses = [i["pipeline_ms"] for i in timed if not i.get("cache_hit")]
    med = lambda xs: int(statistics.median(xs)) if xs else None
    return {
        "chestify_videos": len(checked),
        "chestify_users": len({i["_uid"] for i in real}),
        "chestify_timed_jobs": len(timed),
        "chestify_median_ms": med([i["pipeline_ms"] for i in timed]),
        "chestify_median_hit_ms": med(hits),
        "chestify_median_miss_ms": med(misses),
        "chestify_cache_hit_pct": round(100 * len(hits) / len(timed), 1) if timed else None,
        # Share of a fresh check's time a cache hit saves
        "chestify_cache_savings_pct": round(100 * (1 - med(hits) / med(misses)), 1) if hits and misses else None,
    }


def main():
    db = get_firestore_client()
    items = []
    for snap in db.collection_group("items").stream():
        d = snap.to_dict() or {}
        d["_uid"] = snap.reference.parent.parent.id
        items.append(d)
    print(json.dumps(summarize(items), indent=2))


if __name__ == "__main__":
    main()
