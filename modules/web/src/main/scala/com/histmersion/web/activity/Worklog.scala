package com.histmersion
package web.activity

import api.automation.worklists.{QueueImported, QueueItem, QueueOperations}
import api.kernel.creator.Creation
import api.kernel.operation.Permission
import api.kernel.style.Class
import kernel.Newtype
import kernel.boundary.dom.DomValue
import web.explore.results.Sidebar
import web.kernel.entitlement.Allowed
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}

import com.raquo.laminar.api.L.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Instant, ZoneOffset}

import scala.scalajs.js.URIUtils.encodeURIComponent

final class Worklog(
    transport: Fetcher,
    allowed: Allowed[Permission.ResearchRead],
    writable: Option[Allowed[Permission.ResearchWrite]],
    ticks: EventStream[Unit]
):
  private given Allowed[Permission.ResearchRead] = allowed

  private val request = Request.of(QueueOperations, QueueOperations.ListQueue, transport)
  private val earlier = Request.of(QueueOperations, QueueOperations.ListQueue, transport)
  private val kept: Var[Option[Vector[QueueItem]]] = Var(None)
  private val older: Var[Option[QueueItem.Id]] = Var(None)
  private val reachedBack: Var[Boolean] = Var(false)

  private def page(before: Option[QueueItem.Id]) =
    (QueueImported.List("log"), Some(QueueItem.All(literal = true)), None, None, None, before)

  private def refresh(): Unit = request.run(page(None))

  def element: HtmlElement =
    div(
      Classes.of(Class.ActivityPane),
      writable.map(add),
      p(
        Classes.bound(request.state.map(Sidebar.statusClasses)),
        child.text <-- request.state.map(Sidebar.line[QueueItem.Listing](_ => ""))
      ),
      request.state --> {
        case Loaded.Ready(listing) =>
          kept.update(shown => Some(Worklog.merged(newer = listing.items, shown = shown.getOrElse(Vector.empty))))
          if !reachedBack.now() then older.set(listing.older)
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      earlier.state --> {
        case Loaded.Ready(listing) =>
          kept.update(shown => Some(Worklog.merged(newer = shown.getOrElse(Vector.empty), shown = listing.items)))
          reachedBack.set(true)
          older.set(listing.older)
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      child <-- kept.signal.map {
        case None                         => emptyNode
        case Some(items) if items.isEmpty => p(Classes.of(Class.Status), "Nothing in the worklog yet.")
        case Some(items)                  =>
          div(Worklog.groups(items).map { group =>
            sectionTag(
              h2(group._1.fold("Undated")(Worklog.written(_))),
              ul(
                Classes.of(Class.ActivityList),
                group._2.map { item =>
                  li(
                    Classes.of(Class.ActivityRow),
                    span("#", Worklog.written(item.id)),
                    div(
                      p(Worklog.written(item.text)),
                      item.reason.map(reason => p(Classes.of(Class.Status), Worklog.written(reason))),
                      (item.createdBy.toVector ++ item.closedBy.toVector).distinct.map(job =>
                        a(
                          href := s"/job/${encodeURIComponent(Worklog.written(job))}",
                          "Job ",
                          Worklog.written(job)
                        )
                      )
                    )
                  )
                }
              )
            )
          })
      },
      child <-- older.signal.map(
        _.fold(emptyNode)(before =>
          button(
            typ := "button",
            Classes.of(Class.Btn),
            "Show older",
            disabled <-- earlier.state.map(Activity.loading),
            onClick --> (_ => earlier.run(page(Some(before))))
          )
        )
      ),
      onMountCallback(_ => refresh()),
      ticks --> (_ => refresh())
    )

  private def add(allowed: Allowed[Permission.ResearchWrite]): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val request = Request.of(QueueOperations, QueueOperations.AddItem, transport)
    val text = Var(QueueItem.Text(""))
    val topic = Var(QueueItem.Topic(""))
    form(
      Classes.of(Class.ActivityPane),
      textArea(
        Classes.of(Class.Field),
        aria.label := "Worklog entry",
        controlled(
          value <-- text.signal.map(Worklog.written(_)),
          onInput.mapToValue --> (value => summon[DomValue[QueueItem.Text]].read(value).foreach(text.set))
        )
      ),
      input(
        Classes.of(Class.Field),
        aria.label := "Worklog day",
        placeholder := "YYYY-MM-DD",
        controlled(
          value <-- topic.signal.map(Worklog.written(_)),
          onInput.mapToValue --> (value => summon[DomValue[QueueItem.Topic]].read(value).foreach(topic.set))
        )
      ),
      button(
        Classes.of(Class.Btn),
        typ := "submit",
        "Add entry",
        disabled <-- request.state.map(Activity.loading)
      ),
      onSubmit.preventDefault --> { _ =>
        request.run(
          (
            QueueImported.List("log"),
            QueueItem.Add(
              text = text.now(),
              topic = Option.when(Worklog.written(topic.now()).nonEmpty)(topic.now()),
              status = None,
              reason = None,
              createdAt = None,
              goal = None,
              job = None,
              createdBy = None,
              via = Some(Creation.Via.Web)
            )
          )
        )
      },
      p(Classes.of(Class.Status), child.text <-- request.state.map(Sidebar.line[QueueItem](_ => ""))),
      request.state --> {
        case Loaded.Ready(_) => text.set(QueueItem.Text("")); refresh()
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      }
    )

object Worklog:
  private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

  def merged(newer: Vector[QueueItem], shown: Vector[QueueItem]): Vector[QueueItem] = (newer ++ shown).distinctBy(_.id)

  def groups(items: Vector[QueueItem]): Vector[(Option[QueueItem.Topic], Vector[QueueItem])] =
    val ordered = items.sortBy(_.id)
    ordered
      .map(_.topic)
      .distinct
      .map(topic => topic -> ordered.filter(_.topic == topic))
      .sortBy(group => (Day.of(group._1, group._2), group._2.headOption.map(_.id)))(using
        Ordering.Tuple2(using summon[Ordering[Day]].reverse, summon[Ordering[Option[QueueItem.Id]]])
      )

  type Day = Day.T
  object Day extends Newtype[String, Pure]:
    def of(topic: Option[QueueItem.Topic], items: Vector[QueueItem]): Day =
      val leading = """^(\d{4}-\d{2}-\d{2}).*""".r
      topic.map(value => unwrap(lift.carried[QueueItem.Topic, Pure](value)).trim) match
        case Some(leading(date: String)) => carry(date)
        case _                           => items.flatMap(_.createdAt).maxOption.fold(carry(""))(Stamp.day)

    private[Worklog] def at(instant: Instant): Day = carry(instant.atZone(ZoneOffset.UTC).toLocalDate.toString)

  private object Stamp extends Newtype[Instant, Pure]:
    def day(at: QueueItem.At): Day =
      val instant = unwrap(lift.carried[QueueItem.At, Pure](at))
      Day.at(instant)
