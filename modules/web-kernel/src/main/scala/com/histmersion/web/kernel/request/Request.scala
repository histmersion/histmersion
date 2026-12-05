package com.histmersion.web.kernel.request

import com.histmersion.api.kernel.operation.{Catalogue, Operation, Permission, Requires}
import com.histmersion.web.kernel.entitlement.Allowed
import com.raquo.laminar.api.L.{EventBus, EventStream, Signal}

final class Request[I, O] private (operation: Operation[I, O], transport: Fetcher):
  private val inputs: EventBus[I] = new EventBus[I]

  def run(input: I): Unit = inputs.emit(input)

  val state: Signal[Loaded[O]] =
    inputs.events
      .flatMapSwitch(input => Request.exchange(operation, transport, input))
      .scanLeft[Loaded[O]](Loaded.Idle)((previous, next) => next.after(previous))

object Request:
  def of[Op[_, _], I, O, P <: Permission](
      catalogue: Catalogue[Op],
      declared: Op[I, O] & Requires[P],
      transport: Fetcher
  )(using Allowed[P]): Request[I, O] =
    new Request[I, O](catalogue.operation(declared), transport)

  def bootstrap[Op[_, _], O](
      catalogue: Catalogue[Op],
      declared: Op[Unit, O] & Requires[Permission.InstanceRead],
      transport: Fetcher
  ): Request[Unit, O] =
    new Request[Unit, O](catalogue.operation(declared), transport)

  private def exchange[I, O](operation: Operation[I, O], transport: Fetcher, input: I): EventStream[Loaded[O]] =
    Encoding.call(operation, input) match
      case None       => EventStream.fromValue(Loaded.Garbled)
      case Some(call) =>
        EventStream.merge(
          EventStream.fromValue(Loaded.Loading(None)),
          transport.send(call).map {
            case Fetcher.Answer.Unreachable            => Loaded.Unreachable(None)
            case Fetcher.Answer.Answered(status, body) =>
              Encoding.decoded(operation, status, body) match
                case Encoding.Decoded.Answered(value) => Loaded.Ready(value)
                case Encoding.Decoded.Refused(error)  => Loaded.Failed(error)
                case Encoding.Decoded.Garbled         => Loaded.Garbled
          }
        )
