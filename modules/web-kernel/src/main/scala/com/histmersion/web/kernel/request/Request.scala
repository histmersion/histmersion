package com.histmersion
package web.kernel.request

import api.kernel.operation.{Answer, Catalogue, Input, Operation, Permission, Requires}
import web.kernel.entitlement.Allowed

import com.raquo.laminar.api.L.{EventBus, EventStream, Signal}
import org.scalajs.dom.Blob

final class Request[I, O] private (operation: Operation[I, O], transport: Fetcher):
  private val inputs: EventBus[Request.Payload[I]] = new EventBus[Request.Payload[I]]
  private val shares: EventBus[Option[Fetcher.Share]] = new EventBus[Option[Fetcher.Share]]

  def run(input: I): Unit = inputs.emit(Request.Payload(input, None))

  def upload(input: I, file: Blob): Unit = inputs.emit(Request.Payload(input, Some(file)))

  val sent: Signal[Option[Fetcher.Share]] = shares.events.startWith(None)

  val state: Signal[Loaded[O]] =
    inputs.events
      .flatMapSwitch(input => Request.exchange(operation, transport, input, shares))
      .scanLeft[Loaded[O]](Loaded.Idle)((previous, next) => next.after(previous))

object Request:
  final private case class Payload[I](input: I, file: Option[Blob])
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

  private def exchange[I, O](
      operation: Operation[I, O],
      transport: Fetcher,
      payload: Payload[I],
      shares: EventBus[Option[Fetcher.Share]]
  ): EventStream[Loaded[O]] =
    val encoded = Encoding
      .call(operation, payload.input)
      .filter(_ => payload.file.isEmpty || operation.exchange.input.transfer == Input.Transfer.Streamed)
      .map(call => payload.file.fold(call)(call.carrying))
    encoded match
      case None       => EventStream.fromValue(Loaded.Garbled)
      case Some(call) =>
        EventStream.merge(
          EventStream.fromValue(Loaded.Loading(None)),
          transport
            .sendWatched(call, share => shares.emit(Some(share)))
            .map { answer =>
              shares.emit(None)
              answer match
                case Fetcher.Answer.Unreachable            => Loaded.Unreachable(None)
                case Fetcher.Answer.Answered(status, body) =>
                  Answer.of(operation, status, body) match
                    case Answer.Answered(value) => Loaded.Ready(value)
                    case Answer.Refused(error)  => Loaded.Failed(error)
                    case Answer.Garbled         => Loaded.Garbled
            }
        )
