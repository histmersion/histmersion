---
name: access-control
description: Use when touching authentication, permissions, request handling, sessions or creating endpoints in Histmersion.
---

# Access control (G69–G71, G106, G114, G124)

- **Every request has a resolved `Principal`** before any logic runs. Authentication is in the endpoint definition; key
  comparison is constant-time.
- **Reads are gated like writes.** Anonymous callers get 401/403 unless the operation is declared public.
- **Host and Origin are checked on every request.** The server refuses a non-loopback bind without authentication.
- **A permission is required by type** (`Granted[P]`, minted only by the operations runtime).
- **Permission model:**
  - Permissions are a list, with roles as settings.
  - Agents are capped at the rights of whoever started them.
- **The UI shows only what the user may do,** through `/api/session` entitlements.
- **Creating POSTs are idempotent,** by key or by nature.
- **No GET writes,** except named caches and the log.
