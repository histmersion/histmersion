# Own run supervision inside the server scope

Status: accepted for the M9 S7 implementation.

`DurableSupervisor` owns its worker and lease keeper inside a supervised scope. Its public control
port retains only a mailbox, signals, the held lease and lifecycle state. Neither a scope nor an
owned work handle escapes into the composition or a maintenance controller. The composition creates
the supervisor eagerly so its shared capability belongs to that composition's lifetime; `start`
starts the background work and waits for its first lease poll. Disabled agents take no lease.

The keeper reads lease and stop timings through live graph settings. Its worker uses the configured
set-once pool width. A wakeup retains a signal arriving before a wait, including a request submitted
while the supervisor processes its previous batch. Lifecycle operations serialize startup with
maintenance. Mailbox closure drains outstanding replies rather than abandoning their callers.

`RunMaintenance` stops admissions and joins owned work before entering the database's exclusive
restore bracket. It resumes only after that bracket has reopened the database gate. Resuming takes
over with a fresh owner identity and reconciles before dispatch. A backup can rewind a fence counter;
the new owner also distinguishes the new tenure when a restored row has the same identifier and fence.
No in-memory queue is carried over a restore: dispatch selects the restored database's bounded queue.

`RunGenerations` retains one graph generation for an executing program. `Live.retained` reads through
that caller's pin; `Live.current` continues to read the newest generation. Production builds the run's
model clients, spending terms and transport endpoints from the retained values. The graph releases
retired resources after the program exits. Live authorization and token revocation retain their
admission checks independently of those execution settings.

The shared contracts exercise expiry, shutdown, maintenance, bounded dispatch and execution across
reload. The PostgreSQL restore test replaces an active run with the same identifier, checks its real
process tree is dead, and dispatches the replacement under a fresh tenure. These checks do not establish
watchdog behavior, queued-generation retention, adopted metadata or the public run operations.
