package com.histmersion
package web
import com.histmersion.util.json.RawJson.*
import com.histmersion.util.json.Cursor
import com.histmersion.util.problem.{Legacy, Problem}
import com.histmersion.util.problem.Text.sentence

import com.histmersion.api.Paging
import com.raquo.laminar.api.L.*
import org.scalajs.dom

import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success, Try}
import com.histmersion.api.UiLabels
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
final class PolledList[A](
    fetch: (Option[Paging.Cursor], Option[Paging.Cursor]) => Future[(List[A], Paging.Page)],
    id: A => PolledList.ItemId,
    live: (List[A], Paging.Page) => Boolean,
    after: (ListPaging.Listing[A], List[A]) => Unit = (_: ListPaging.Listing[A], _: List[A]) => (),
    later: (Poll.Revision, () => Unit) => PolledList.TimerId = (ms, f) =>
      PolledList.TimerId(dom.window.setTimeout(() => f(), ms.value)),
    cancel: PolledList.TimerId => Unit = id => dom.window.clearTimeout(id.value)
)(using ExecutionContext, CanEqual[A, A]):

  val listing: Var[ListPaging.Listing[A]] = Var(ListPaging.Listing.empty[A])
  val loaded: Var[PolledList.Loaded] = Var(PolledList.Loaded.Pending)
  val older: Var[PolledList.Older] = Var(PolledList.Older.Newest)
  val failure: Var[Option[Problem]] = Var(None)

  private val restarting: Var[Boolean] = Var(false)
  def loading: Signal[Boolean] = restarting.signal
  private val latest = Latest()
  private var timer: PolledList.TimerId = PolledList.TimerId(0)
  private var delay: Option[Poll.Revision] = None
  private var mounted: Boolean = false

  def open(): Unit = { mounted = true; loaded.set(PolledList.Loaded.Pending); restart() }

  def close(): Unit = { mounted = false; cancel(timer); delay = None; latest.cancel(); restarting.set(false) }

  def lifecycle: Modifier[HtmlElement] = List(onMountCallback(_ => open()), onUnmountCallback(_ => close()))

  def restart(): Unit = load(reset = true, changed = Poll.DataChanged.Changed)

  def refresh(changed: Poll.DataChanged = Poll.DataChanged.Unchanged): Unit = load(reset = false, changed)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  private def load(reset: Boolean, changed: Poll.DataChanged): Unit =
    if mounted then
      cancel(timer)
      val cur = listing.now()
      val upTo = if reset then None else ListPaging.pollUpTo(cur, a => id(a).value).map(Paging.Cursor(_))
      older.set(PolledList.Older.Newest)
      if reset then restarting.set(true)
      val ticket = latest.start()
      fetch(upTo, None).onComplete(r =>
        if mounted && latest.isCurrent(ticket) then answered(r, cur, upTo, reset, changed)
      )

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  private[web] def answered(
      r: Try[(List[A], Paging.Page)],
      cur: ListPaging.Listing[A],
      upTo: Option[Paging.Cursor],
      reset: Boolean,
      changed: Poll.DataChanged
  ): Unit =
    restarting.set(false)
    r match
      case Failure(_) if upTo.isDefined => restart()
      case Failure(e)                   =>
        failure.set(Some(Problem.Unclassified(Legacy.Text(e.getMessage))))
        schedule(Some(Poll.Revision(Poll.MaxMs)))
      case Success((rows, page)) =>
        val next = if upTo.isEmpty then ListPaging.first(rows, page) else ListPaging.polled(cur, rows, page)
        val moved = changed.changed || next != cur
        if !reset && loaded.now().loaded then after(cur, rows)
        failure.set(None)
        listing.set(next)
        loaded.set(PolledList.Loaded.Loaded)
        schedule(
          Poll.next(
            delay,
            (if live(rows, page) then Poll.LiveMode.Live else Poll.LiveMode.Paused),
            (if moved then Poll.DataChanged.Changed else Poll.DataChanged.Unchanged)
          )
        )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def showOlder(): Unit =
    listing.now().page.next.foreach { cursor =>
      if mounted then
        cancel(timer)
        older.set(PolledList.Older.Older)
        val ticket = latest.start()
        fetch(None, Some(cursor)).onComplete { r =>
          if mounted && latest.isCurrent(ticket) then
            older.set(PolledList.Older.Newest)
            r match
              case Failure(e) =>
                failure.set(Some(Problem.Unclassified(Legacy.Text(e.getMessage))));
                schedule(Some(Poll.Revision(Poll.MaxMs)))
              case Success((rows, page)) =>
                failure.set(None)
                listing.update(ListPaging.appended(_, rows, page, a => id(a).value))
                schedule(
                  Poll.next(
                    delay,
                    (if live(listing.now().rows, page) then Poll.LiveMode.Live else Poll.LiveMode.Paused),
                    changed = Poll.DataChanged.Unchanged
                  )
                )
        }
    }

  private def schedule(next: Option[Poll.Revision]): Unit =
    delay = next
    next.foreach(ms => timer = later(ms, () => refresh()))

  def item: Signal[Option[A]] = listing.signal.map(_.rows.headOption)

  def olderButton: HtmlElement =
    ListPaging.olderButton(listing.signal.map(_.hasOlder), older.signal.map(_.older), () => showOlder())

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def errorLine(what: UiLabels.Text): HtmlElement =
    div(
      child.maybe <-- failure.signal.map(
        _.map(m => ErrorLine.text(Problem.Unclassified(Legacy.Text(s"${what.value}: ${m.sentence}"))))
      )
    )

object PolledList:
  type ItemId = ItemId.T
  object ItemId extends Newtype[String, Pure]
  type TimerId = TimerId.T
  object TimerId extends Newtype[Int, Pure]

  enum Loaded derives CanEqual:
    case Loaded, Pending
  object Loaded:
    extension (loaded: Loaded) def loaded: Boolean = loaded == Loaded
  enum Older derives CanEqual:
    case Older, Newest
  object Older:
    extension (older: Older) def older: Boolean = older == Older
  enum Restarting derives CanEqual:
    case Restarting, Running
  object Restarting:
    extension (restarting: Restarting) def restarting: Boolean = restarting == Restarting

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def single[A](
      fetch: () => Future[A],
      live: A => Boolean,
      after: (Option[A], A) => Unit = (_: Option[A], _: A) => (),
      later: (Poll.Revision, () => Unit) => TimerId = (ms, f) => TimerId(dom.window.setTimeout(() => f(), ms.value)),
      cancel: TimerId => Unit = id => dom.window.clearTimeout(id.value)
  )(using ExecutionContext, CanEqual[A, A]): PolledList[A] =
    PolledList[A](
      fetch = (_, _) => fetch().map(a => (List(a), Paging.Page.empty)),
      id = _ => ItemId(""),
      live = (rows, _) => rows.exists(live),
      after = (cur, rows) => rows.headOption.foreach(after(cur.rows.headOption, _)),
      later = later,
      cancel = cancel
    )
