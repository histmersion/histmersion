object Wiring:
  val nested = Some(
    RunStorage.postgres(database.transactor, clock, ids(clock), documents = RunServiceContract.documents)
  )
  val named = RunStorage.postgres(
    transactor = database.transactor,
    clock = clock,
    ids = ids(clock),
    documents = RunServiceContract.documents
  )
  val complete = RunStorage.postgres(database.transactor, clock, ids(clock), documents)
  val other = Other.postgres(database.transactor, clock, ids(clock))
