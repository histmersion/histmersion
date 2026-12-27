# 0118. The server supervises the bundled PostgreSQL when its URL names the bundled cluster

- Status: accepted
- Date: 2026-12-26

## Context

The installed app runs its own PostgreSQL from the bundle's `pg/`, with its cluster in `<data>/pg` on the loopback
port `histmersion.runtime.pg-port` (5433). Master's server started it before migrating (initdb on the first run),
adopted one already running on its cluster, and stopped it from a shutdown hook. Next relocated `pg/` but started
nothing, so after the cut-over the installed service would have had no database. The owner decided on 2026-12-26 that
next's server supervises the cluster itself, with master's behaviour.

Next has no built-in database URL: the installer writes the bundled URL into the settings file when none is there,
and a person may point `histmersion.db.url` at another server (issue #103 plans that as a feature). Master instead
rewrote `db.url` to the bundled port whenever the runtime was on.

## Decision

- The cluster is supervised only when the bundled runtime is on (`histmersion.runtime.enabled`, or a bundle detected
  beside the executable) **and** `histmersion.db.url` is a loopback URL on `histmersion.runtime.pg-port`
  (`Cluster.supervision`). Any other URL is an external database: nothing is started or stopped. The URL is never
  rewritten.
- Before anything runs, the facts are read and a pure plan is made (`Cluster.plan`): a data directory of another
  major version is refused (no upgrade), a directory that is not a cluster is refused, our cluster running on the
  configured port is adopted, our cluster running on another port is refused, a port another server answers on is
  refused, an absent cluster is initialised (UTF8, locale C, SCRAM with the configured login and password, as master)
  and then started, a stopped one started.
- The server starts it with `pg_ctl start -w -t <start-seconds>`, listening on 127.0.0.1 only with no Unix socket and
  master's tuning (`runtime.postgres.*`, "auto" from the machine's memory). The configured database is created if
  absent. The extensions come from the migrations, as on any other server.
- Supervision is a bracket around opening the database: when the server's work ends, or the process is asked to end
  (a shutdown hook, `util.runtime.Shutdown`), the cluster it started or adopted is stopped with `-m fast`, then
  `-m immediate` if the fast stop failed or took longer than `stop-seconds`.
- A start that fails is refused with the tail of the cluster's server log (`<data>/logs/postgres.log`: at most its last
  16 KiB, of which the last 40 lines), so the refusal says why: a port already bound, a configuration error, no
  shared memory.
- The port is checked with `pg_isready`, which sees only a listener. On Linux a port held by an outgoing connection
  (or one in TIME_WAIT) cannot be bound by a listener even with `SO_REUSEADDR`, which macOS allows; a port inside the
  kernel's ephemeral range (Linux 32768–60999, macOS 49152–65535) can therefore look free and still fail the start.
  The default `pg-port` (5433) is outside both, and the supervisor's tests pick their scratch clusters' ports below
  them (30000–32767), where a concurrent suite's connections to the test cluster never take one.

## Consequences

- An installed next serves after a restart, a crash (the next start adopts the running cluster) and a first install.
- A person who points `db.url` elsewhere keeps the bundle's binaries and converter but no supervised cluster, with no
  setting to switch off.
- A PostgreSQL major upgrade of the bundle is refused at start until the upgrade step exists.
- A supervisor that adopts a cluster stops it when it ends, as master did; another supervisor of the same cluster
  then finds it stopped and reports the failed stops.

## Code

`modules/util/data/model/.../util/data/cluster/Cluster.scala` (the plan, the facts, the refusals, the options),
`Tuning.scala` (the memory settings), `modules/util/data/infra/.../util/data/cluster/Supervisor.scala` (the
processes and files), `modules/util/database/infra/.../util/database/Provisioning.scala` (the database),
`modules/util/runtime/model/.../util/runtime/Shutdown.scala` (the hook), `config/data/ClusterConfig.scala` (the
settings), `server/Serving.scala` (`cluster`, the bracket around `Database.open`).
