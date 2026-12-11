# StockFlow AI

Java 17 order fulfillment and inventory management with MySQL reservation, idempotency, Redis caching and rate limiting, and human-approved Agent operations.

Copy .env.example to .env, set local database passwords and a random 32-byte Base64 JWT secret, then run docker compose up -d --build --wait. Open the local port configured by STOCKFLOW_PORT. MOCK is the default and requires no model credential. Run mvn verify for unit checks and scripts/verify_ai.py for HTTP checks against a disposable Compose database.

See the [Chinese README](README.md) for architecture, deployment, tests, and known limitations.
