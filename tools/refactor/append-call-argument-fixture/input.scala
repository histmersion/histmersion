object Wiring:
  val nested = Some(RunStorage.postgres(database.transactor, clock, ids(clock)))
  val named = RunStorage.postgres(transactor = database.transactor, clock = clock, ids = ids(clock))
  val complete = RunStorage.postgres(database.transactor, clock, ids(clock), documents)
  val other = Other.postgres(database.transactor, clock, ids(clock))
