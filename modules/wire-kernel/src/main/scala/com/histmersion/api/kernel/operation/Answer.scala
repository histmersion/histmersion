package com.histmersion.api.kernel.operation

import com.histmersion.api.kernel.problem.Error
import sttp.tapir.DecodeResult

enum Answer[+O] derives CanEqual:
  case Answered(value: O)
  case Refused(error: Error)
  case Garbled

object Answer:
  def of[I, O](operation: Operation[I, O], status: Int, body: String): Answer[O] =
    if status >= 200 && status < 300 then
      operation.exchange.output.read(status, body) match
        case DecodeResult.Value(value) => Answered(value)
        case _                         => Garbled
    else
      Operation.json[Error].codec.decode(body) match
        case DecodeResult.Value(error) => Refused(error)
        case _                         => Garbled
