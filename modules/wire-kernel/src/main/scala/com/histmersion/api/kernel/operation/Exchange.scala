package com.histmersion.api.kernel.operation

import com.histmersion.api.kernel.problem.Error
import sttp.model.StatusCode
import sttp.tapir.PublicEndpoint

final class Exchange[I, O] private (val method: Command.Method, val input: Input[I], val output: Output[O]):
  def endpoint: PublicEndpoint[I, (StatusCode, Error), O, Any] =
    Operation.answering.method(Command.sent(method)).in(input.endpoint).out(output.endpoint)

object Exchange:
  def get[I, O](input: Input[I], output: Output[O]): Exchange[I, O] = Exchange(Command.Method.Get, input, output)
  def post[I, O](input: Input[I], output: Output[O]): Exchange[I, O] = Exchange(Command.Method.Post, input, output)
  def put[I, O](input: Input[I], output: Output[O]): Exchange[I, O] = Exchange(Command.Method.Put, input, output)
  def patch[I, O](input: Input[I], output: Output[O]): Exchange[I, O] = Exchange(Command.Method.Patch, input, output)
  def delete[I, O](input: Input[I], output: Output[O]): Exchange[I, O] = Exchange(Command.Method.Delete, input, output)
