from stats import summarize

items = [
    {"_uid": "a", "status": "verified", "pipeline_ms": 1000, "cache_hit": True},
    {"_uid": "a", "status": "false", "pipeline_ms": 20000, "cache_hit": False},
    {"_uid": "b", "status": "misleading"},
    {"_uid": "c", "status": "error"},
    {"_uid": "d", "status": "verified", "placeholder": True},
]
s = summarize(items)
assert s["chestify_videos"] == 3 and s["chestify_users"] == 3, s
assert s["chestify_cache_hit_pct"] == 50.0 and s["chestify_cache_savings_pct"] == 95.0, s
print("ok")
