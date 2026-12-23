# Why things are the way they are

## The browser never waits
- **Why:** a check takes many seconds, and a phone browser drops long requests.
- **How:** the page saves the link in Firestore. A listener in the backend picks it up, runs the check and writes the verdict back. The page updates by itself.
- **Trade-off:** only one backend may listen. A second one would process every video twice.

## One analysis per video, shared by everyone
- **Why:** the free Gemini tier refused calls after 4 or 5 searches. Checking the same viral video twice wastes a call.
- **How:** the result is saved under the video's ID for 7 days (`services/firestore_listener.py`). "Check again" gets a fresh one.
- **Trade-off:** a verdict can be up to 7 days old. For news that matters.

## Limits and retries
- **Retries:** up to 3 tries, and only when Gemini is busy. It waits 2 and 4 seconds for a rate limit, 10 and 30 when it's overloaded. A used-up daily quota isn't retried.
- **Daily limit:** at most 150 new checks a day for the whole app, counted in a transaction. If the counter itself fails, the check goes ahead, because a broken counter shouldn't stop users.

## A Spring Boot gateway for chat and suggestions
- **Why:** login checks, rate limits and failure handling in one place, before a request reaches the backend.
- **How:** Firebase tokens, 10 requests a minute for each user, a circuit breaker and tracing. See [gateway/README.md](gateway/README.md).
- **Retries only if the connection never opened.** After that, the backend may already have paid for a Gemini call.
- **Trade-off:** one more service to run and pay for. The rate limit lives in memory, so it only works with one copy. For two endpoints it's more than strictly needed.

## Timing every check
Each check saves `pipeline_ms` (from pickup to verdict) and `cache_hit`. `backend/scripts/stats.py` reads them and prints the medians. It never writes.
