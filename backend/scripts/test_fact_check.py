"""Self-check without network: python scripts/test_fact_check.py"""
import sys
from pathlib import Path
from types import SimpleNamespace as NS

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from services import ai_service, firestore_listener  # noqa: E402

calls = []


def fake_generate(model, contents, config=None):
    calls.append((contents, config))
    if config:  # the search call
        web = NS(uri="https://who.int/lemon", title="who.int")
        return NS(text="WHO says no", candidates=[NS(grounding_metadata=NS(grounding_chunks=[NS(web=web)], grounding_supports=[]))])
    return NS(text='{"accuracy_score": 1, "sources_against": [{"domain": "who.int", "point": "no"}]}', candidates=[])


ai_service.initialize_gemini = lambda: NS(models=NS(generate_content=fake_generate))
ai_service._resolve_redirect = lambda url: url
result = ai_service.analyze_content("Lemon water cures cancer", "", "https://example.com")

# It searches first, scores with what it found, and keeps the sources of the search.
assert len(calls) == 2 and calls[0][1].tools[0].google_search is not None and calls[1][1] is None
assert "WHO says no" in calls[1][0] and "who.int/lemon" in calls[1][0]
assert result["verdict"] == "false" and result["sources_against"][0]["domain"] == "who.int"


def cached(sources):
    data = {"version": firestore_listener.CACHE_VERSION, "created_at": firestore_listener.datetime.now(firestore_listener.timezone.utc),
            "result": {"verdict": "unverified", "sources": sources}}
    firestore_listener._cache_ref = lambda db, key: NS(get=lambda: NS(exists=True, to_dict=lambda: data))
    return firestore_listener.get_cached_analysis(None, "k")


assert cached([]) is None and cached([{"domain": "who.int"}]) is not None
print("ok")
