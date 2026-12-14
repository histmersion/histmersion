# Initialize PostGIS in database sessions

Date: 2026-12-14

The database pool initializes the visible PostGIS library when each physical connection is
created. An empty database can still open before its first migration: the session checks
whether `postgis_lib_version()` exists before calling it. After successful migration, the
application pool evicts its bootstrap connections and borrows an initialized replacement.
Later replacement connections execute the same initialization. The separate advisory-lock
pool retains its ownership while the application pool replaces its sessions.

This establishes a required database extension before interactive requests use its functions.
It reads no application rows, changes no schema or global PostgreSQL setting, and keeps the
configured pool size and idle policy. A failure remains a structured database disconnection
problem and prevents successful startup.

On the restored 26,220-asset copy, a fresh backend's geo query had 3.021 ms planning and
67.950 ms execution, despite only 4.269 ms inside its plan nodes and no JIT. Calling the
PostGIS library-version function before that query yielded 1.196 ms planning and 2.391 ms
execution, including 2.306 ms in plan nodes. These observations identify extension initialization
outside the query's main plan as interactive setup work; they do not prove the full HTTP budget.

`PostgresSessionSuite` exercises opening an empty database, replacing its bootstrap connection
after migration and reading geometry. A separate local fixture records the backend id when
its visible library initializer is called, proving that newly allocated physical pool sessions
run initialization individually. It imposes no timing threshold on that synthetic fixture.
