package com.histmersion
package web

import hearth.kindlings.optics.syntax.*

import com.histmersion.api.instance.{UiConfig, UiNotices}
import com.histmersion.api.instance.UiNotices.{Board, Counter, Counters}
import com.histmersion.web.ui.Layout
import com.raquo.laminar.api.L.*
import org.scalajs.dom

import scala.collection.mutable
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

object Notices:
  type Spoken = Spoken.T
  object Spoken extends Newtype[String, Pure]:
    given Display[T] = Display(_.value)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def boardOf(key: WindowKey): Option[Board] = Board.parse(Board.Wire(key.wire.value))

  def toMark(open: List[WindowKey], cs: Map[Board.Wire, Counter]): List[(Board, Counter.Latest)] =
    open.flatMap(boardOf).distinct.flatMap { b =>
      cs.get(b.wire).filter(_.fresh.fresh).flatMap(_.latest).map(b -> _)
    }

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def seenAt(c: Counter, at: Counter.Seen): Counter =
    val s = UiNotices.advance(c.seen, at)
    c.modify(_.seen)
      .setTo(Some(s))
      .modify(_.fresh)
      .setTo((if UiNotices.fresh(c.latest, Some(s)) then Counter.Fresh.Fresh else Counter.Fresh.Seen))

  def anyFresh(cs: Map[Board.Wire, Counter], shown: Board => Boolean): Boolean =
    cs.values.exists(c => c.fresh.fresh && Board.parse(c.key).exists(shown))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def spoken(c: Option[Counter]): Spoken =
    val count = c.flatMap(x => UiNotices.badge(x.count)).map(n => s"$n open")
    val news = Option.when(c.exists(_.fresh.fresh))("something new")
    Spoken((count.toList ++ news).mkString(", "))

  private val boards = Var(Map.empty[Board.Wire, Counter])
  private val glance = Var(Option.empty[UiNotices.AgentsGlance])

  def agents: Signal[Option[UiNotices.AgentsGlance]] = glance.signal.distinct

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def counter(b: Board): Signal[Option[Counter]] = boards.signal.map(_.get(b.wire)).distinct

  def anyFresh(shown: Board => Boolean): Signal[Boolean] = boards.signal.map(anyFresh(_, shown)).distinct

  private var generation = 0
  private var soon = 0
  private val sending = mutable.Map.empty[Board, Counter.Latest]
  private var installed = false

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  private def apply(cs: Counters): Unit =
    boards.set(cs.boards.map(c => c.key -> c).toMap)
    glance.set(cs.agents)

  @tolerated(LintRule.RawRequest, "pending G107 (requests through the one Request type)")
  def refresh(after: Map[Board.Wire, Counter] => Unit = _ => ()): Unit =
    generation += 1
    val mine = generation
    ApiClient.uiCounters().foreach { cs =>
      if mine == generation then
        apply(cs)
        after(boards.now())
    }

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def refreshSoon(): Unit =
    dom.window.clearTimeout(soon)
    soon = dom.window.setTimeout(() => refresh(), Layout.countersRefreshMs.value)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def ownWrite(b: Board): Unit =
    val had = boards.now().get(b.wire).exists(_.fresh.fresh)
    dom.window.clearTimeout(soon)
    soon = dom.window.setTimeout(
      () =>
        refresh { cs =>
          if !had then cs.get(b.wire).filter(_.fresh.fresh).flatMap(_.latest).foreach(at => mark(b, at))
        },
      Layout.countersRefreshMs.value
    )

  @tolerated(LintRule.RawRequest, "pending G107 (requests through the one Request type)")
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def mark(b: Board, at: Counter.Latest): Unit =
    boards.update(m => m.get(b.wire).fold(m)(c => m.updated(b.wire, seenAt(c, Counter.Seen(at.value)))))
    if !sending.get(b).exists(_.value >= at.value) then
      sending(b) = at
      generation += 1
      ApiClient.markSeen(b.wire, Counter.Seen(at.value)).onComplete { r =>
        if sending.get(b).contains(at) then sending.remove(b)
        r.fold(_ => refresh(), cs => { generation += 1; apply(cs) })
      }

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def install(ui: UiConfig): Unit =
    if !installed then
      installed = true
      refresh()
      val every = math.max(5, ui.countersPollSeconds.value) * 1000
      dom.window.setInterval(() => if !dom.document.hidden then refresh(), every)
      dom.document.addEventListener("visibilitychange", (_: dom.Event) => if !dom.document.hidden then refresh())
      UiState.open.signal
        .combineWith(Router.route, boards.signal)
        .foreach { (open, page, cs) =>
          toMark(open ++ Route.board(page).toList, cs).foreach((b, at) => mark(b, at))
        }(using unsafeWindowOwner)
