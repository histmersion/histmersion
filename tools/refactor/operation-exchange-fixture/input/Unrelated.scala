package unrelated

import com.histmersion.api.kernel.operation.Fixture

object Unrelated:
  final case class Operation(endpoint: Fixture.Endpoint)
  val untouched = Operation(endpoint = Fixture.Operation.answering.get)
