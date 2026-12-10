package com.histmersion.api.kernel.operation

import com.histmersion.api.kernel.problem.Error
import sttp.tapir.DecodeResult

enum Answer[+O] derives CanEqual:
  case Answered(value: O)
  case Refused(error: Error)
  case Garbled

object Answer:
  def of[I, O](operation: Operation[I, O], status: Int, body: String): Answer[O] =
    of(operation, Output.Reply.text(status, body))

  def of[I, O](operation: Operation[I, O], reply: Output.Reply): Answer[O] =
    if reply.status.code >= 200 && reply.status.code < 300 then
      operation.exchange.output.read(reply) match
        case DecodeResult.Value(value) => Answered(value)
        case _                         => Garbled
    else
      Operation.json[Error].codec.decode(reply.text) match
        case DecodeResult.Value(error) => Refused(error)
        case _                         => Garbled
