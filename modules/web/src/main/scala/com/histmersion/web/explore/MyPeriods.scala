package com.histmersion
package web.explore

import api.kernel.operation.Permission
import api.kernel.style.Class
import api.kernel.time.Year
import api.personal.{Bookmark, PersonalOperations, Target}
import kernel.boundary.dom.DomValue
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}

import com.raquo.laminar.api.L.*

final class MyPeriods(held: Entitlements, transport: Fetcher, filter: Signal[Filter], choose: MyPeriods.Span => Unit)(
    using Allowed[Permission.PersonalRead]
):
  private val listed: Request[MyPeriods.Asked, Vector[Bookmark]] =
    Request.of(PersonalOperations, PersonalOperations.Bookmarks, transport)
  private val naming: Var[Option[String]] = Var(None)

  private def reload(): Unit = listed.run((Some(Target.Kind.Period), None, None))

  def items: Signal[Vector[HtmlElement]] =
    listed.state
      .map(_.shown.fold(Vector.empty[Bookmark])(MyPeriods.periods))
      .combineWith(filter.map(MyPeriods.Span.of).distinct, naming.signal)
      .map((mine, current, named) =>
        val keeping = held
          .allowed[Permission.PersonalWrite]
          .toVector
          .flatMap(writing => current.toVector.map(span => keep(span, named)(using writing)))
        Option.when(mine.nonEmpty || keeping.nonEmpty)(li(Classes.of(Class.SuggestHead), "My periods")).toVector ++
          mine.flatMap(row) ++ keeping
      )

  def binders: Modifier[HtmlElement] = onMountCallback(_ => reload())

  def keepable: Boolean = held.allowed[Permission.PersonalWrite].isDefined

  def name(suggested: String): Unit = naming.set(Some(suggested))

  private def row(mark: Bookmark): Option[HtmlElement] =
    MyPeriods.Span.of(mark.target).map { period =>
      li(
        Classes.of(Class.SuggestItem),
        role := "menuitem",
        span(MyPeriods.name(mark)),
        span(Classes.of(Class.Muted), period.label),
        onClick --> (_ => choose(period)),
        held.allowed[Permission.PersonalWrite].fold(emptyNode)(writing => remove(mark)(using writing))
      )
    }

  private def remove(mark: Bookmark)(using Allowed[Permission.PersonalWrite]): HtmlElement =
    val gone = Request.of(PersonalOperations, PersonalOperations.RemoveBookmark, transport)
    button(
      typ := "button",
      Classes.of(Class.ChipX),
      aria.label := s"Remove ${MyPeriods.name(mark)} from my periods",
      "×",
      onClick.stopPropagation --> (_ => gone.run(mark.id)),
      gone.state --> {
        case Loaded.Ready(_)                                                                             => reload()
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      }
    )

  private def keep(span: MyPeriods.Span, named: Option[String])(using Allowed[Permission.PersonalWrite]): HtmlElement =
    val add = Request.of(PersonalOperations, PersonalOperations.AddBookmark, transport)
    named match
      case None =>
        li(
          Classes.of(Class.SuggestItem),
          role := "menuitem",
          s"Keep ${span.label} as one of my periods…",
          onClick.stopPropagation --> (_ => naming.set(Some("")))
        )
      case Some(typed) =>
        li(
          Classes.of(Class.SuggestItem),
          form(
            Classes.of(Class.BtnGroup),
            onSubmit.preventDefault --> { _ =>
              MyPeriods.kept(span, naming.now().getOrElse(typed)).foreach(add.run)
            },
            input(
              typ := "text",
              Classes.of(Class.Field),
              aria.label := s"Name for ${span.label}",
              placeholder := "Name of the period",
              controlled(
                value <-- naming.signal.map(_.getOrElse(typed)),
                onInput.mapToValue --> (text => naming.set(Some(text)))
              ),
              onKeyDown.filter(_.key == "Escape").stopPropagation --> (_ => naming.set(None)),
              onMountCallback(context => context.thisNode.ref.focus())
            ),
            button(typ := "submit", Classes.of(Class.Btn, Class.BtnPrimary), "Keep")
          ),
          add.state --> {
            case Loaded.Ready(_) =>
              naming.set(None)
              reload()
            case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
          }
        )

object MyPeriods:
  type Asked = (Option[Target.Kind], Option[Bookmark.Words], Option[Bookmark.Limit])

  final case class Span(from: Year, to: Year) derives CanEqual:
    def label: String = Year.span(start = Some(from), end = Some(to))

    def target: Target =
      Target(Target.Kind.Period, None, None, None, None, from = Some(from), to = Some(to), view = None)

  object Span:
    def of(filter: Filter): Option[Span] = filter.from.zip(filter.to).map((from, to) => Span(from = from, to = to))

    def of(target: Target): Option[Span] =
      Option
        .when(target.kind == Target.Kind.Period)(target.from.zip(target.to))
        .flatten
        .map((from, to) => Span(from = from, to = to))

  def periods(marks: Vector[Bookmark]): Vector[Bookmark] = marks.filter(mark => Span.of(mark.target).isDefined)

  def name(mark: Bookmark): String =
    mark.label.fold(summon[DomValue[Target.Title]].write(mark.title))(label =>
      summon[DomValue[Bookmark.Label]].write(label)
    )

  def kept(span: Span, typed: String): Option[Bookmark.New] =
    summon[DomValue[Target.Title]].read(typed.trim).toOption.filter(_ => typed.trim.nonEmpty).map { title =>
      Bookmark.New(span.target, summon[DomValue[Bookmark.Label]].read(typed.trim).toOption, Some(title))
    }
