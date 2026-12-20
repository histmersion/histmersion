package com.histmersion
package web.explore.results

import web.kernel.request.{Loaded, Request}

import com.raquo.laminar.api.L.*

final class Pages[I, O, A, N, K](
    request: Request[I, O],
    page: O => (Vector[A], Option[N])
)(using Paged.Keyed[A, K]):
  private val held: Var[Paged[A, N]] = Var(Paged.empty)
  private val turn: Var[Pages.Turn] = Var(Pages.Turn.First)

  val rows: Signal[Paged[A, N]] = held.signal

  val state: Signal[Loaded[O]] = request.state

  def ask(input: I): Unit =
    turn.set(Pages.Turn.First)
    request.run(input)

  def more(input: N => I): Unit =
    held.now().next.foreach { following =>
      turn.set(Pages.Turn.More)
      request.run(input(following))
    }

  def binders: Modifier[HtmlElement] =
    request.state --> {
      case Loaded.Ready(answer) =>
        val (found, following) = page(answer)
        turn.now() match
          case Pages.Turn.First => held.set(Paged.first(found, following))
          case Pages.Turn.More  => held.update(_.appended(found, following))
      case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
    }

object Pages:
  enum Turn derives CanEqual:
    case First
    case More
