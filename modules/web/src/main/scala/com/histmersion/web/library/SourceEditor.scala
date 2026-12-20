package com.histmersion
package web.library

import api.kernel.operation.Permission
import api.kernel.style.Class
import api.kernel.time.Year
import api.library.LibraryOperations
import api.library.sources.Source
import kernel.boundary.dom.DomValue
import web.explore.results.Sidebar
import web.kernel.entitlement.Allowed
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}

import com.raquo.laminar.api.L.*

final class SourceEditor(
    source: Source.Detail,
    allowed: Allowed[Permission.LibraryWrite],
    transport: Fetcher,
    saved: () => Unit = () => ()
):
  private given Allowed[Permission.LibraryWrite] = allowed
  private val request = Request.of(LibraryOperations, LibraryOperations.PatchSource, transport)
  private val title: Var[Option[Source.Title]] = Var(Some(source.title))
  private val authors: Var[Vector[Source.Author]] = Var(source.authors)
  private val year: Var[Option[Year]] = Var(source.year)
  private val venue: Var[Option[Source.Venue]] = Var(source.venue)
  private val doi: Var[Option[Source.Doi]] = Var(source.doi)
  private val status: Var[Source.Status] = Var(source.status)
  private val topics: Var[Vector[Source.Topic]] = Var(source.topics)
  private val regions: Var[Vector[Source.Region]] = Var(source.regions)
  private val tags: Var[Vector[Source.Tag]] = Var(source.tags)
  private val from: Var[Option[Year]] = Var(source.periodStart)
  private val to: Var[Option[Year]] = Var(source.periodEnd)
  private val summary: Var[Option[Source.Summary]] = Var(source.summary)
  private val notes: Var[Option[Source.Notes]] = Var(source.notes)
  private val expected: Var[Source.At] = Var(source.updatedAt)
  private val baseline: Var[Source.Detail] = Var(source)
  private val invalid: Var[Set[SourceEditor.Field]] = Var(Set.empty)
  private val saving: Var[SourceEditor.Saving] = Var(SourceEditor.Saving.Ready)
  private val complete: Signal[Boolean] = from.signal
    .combineWith(to.signal, baseline.signal)
    .map((first, last, original) =>
      (first.isDefined == last.isDefined) && (first.isDefined || original.periodStart.isEmpty)
    )

  def element: HtmlElement = form(
    Classes.of(Class.LibraryEditor),
    h2("Edit source"),
    field(SourceEditor.Field.Title, title),
    many("Authors (one per line)", authors),
    field(SourceEditor.Field.Year, year),
    field(SourceEditor.Field.Venue, venue),
    field(SourceEditor.Field.Doi, doi),
    label(
      "Status",
      select(
        Classes.of(Class.Field),
        value := source.status.toString,
        Source.Status.values.toVector.map(each => option(value := each.toString, each.toString)),
        onChange.mapToValue --> (raw => Source.Status.values.find(_.toString == raw).foreach(status.set))
      )
    ),
    many("Topics (one per line)", topics),
    many("Regions (one per line)", regions),
    many("Tags (one per line)", tags),
    field(SourceEditor.Field.From, from),
    field(SourceEditor.Field.To, to),
    p(
      Classes.of(Class.Status, Class.StatusFailed),
      child.text <-- complete.map(ready => if ready then "" else "Keep both period endpoints or enter a start and end.")
    ),
    label(
      "Summary",
      textArea(
        Classes.of(Class.Field),
        value := source.summary.fold("")(LibraryPage.written(_)),
        onInput.mapToValue --> (raw => summary.set(summon[DomValue[Source.Summary]].read(raw).toOption))
      )
    ),
    label(
      "Notes",
      textArea(
        Classes.of(Class.Field),
        value := source.notes.fold("")(LibraryPage.written(_)),
        onInput.mapToValue --> (raw => notes.set(summon[DomValue[Source.Notes]].read(raw).toOption))
      )
    ),
    p(
      Classes.bound(request.state.map(Sidebar.statusClasses)),
      child.text <-- request.state.map(Sidebar.line[Source.Shown](_ => "Saved"))
    ),
    request.state --> {
      case Loaded.Ready(shown) =>
        baseline.set(shown.source); expected.set(shown.source.updatedAt); saving.set(SourceEditor.Saving.Ready); saved()
      case Loaded.Loading(_) => saving.set(SourceEditor.Saving.Pending)
      case Loaded.Idle | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) =>
        saving.set(SourceEditor.Saving.Ready)
    },
    button(
      Classes.of(Class.Btn),
      typ := "submit",
      "Save source",
      disabled <-- invalid.signal
        .combineWith(complete, saving.signal)
        .map((invalid, ready, saving) => invalid.nonEmpty || !ready || saving == SourceEditor.Saving.Pending)
    ),
    onSubmit.preventDefault --> (_ =>
      if invalid.now().isEmpty && (from.now().isDefined == to.now().isDefined) &&
        (from.now().isDefined || baseline.now().periodStart.isEmpty) && saving.now() == SourceEditor.Saving.Ready
      then
        request.run(
          (
            source.citekey,
            Source.Patch(
              metadata = Some(
                Source.Patch.Metadata(
                  Some(title.now()),
                  Some(Some(authors.now())),
                  Some(year.now()),
                  Some(venue.now()),
                  Some(doi.now()),
                  Some(Some(status.now())),
                  None,
                  None,
                  None
                )
              ),
              summary = summary.now(),
              body = None,
              notes = notes.now(),
              topics = Some(topics.now()),
              regions = Some(regions.now()),
              period = from.now().zip(to.now()).map((start, end) => Source.Patch.Span(start = start, end = end)),
              tags = Some(Source.Patch.Tags(add = None, remove = None, replace = Some(tags.now()))),
              findings = None,
              edges = None,
              ifUpdatedAt = Some(expected.now()),
              createdBy = None,
              via = None
            ),
            Source.Strict(literal = false)
          )
        )
    )
  )

  private def field[T](field: SourceEditor.Field, state: Var[Option[T]])(using dom: DomValue[T]): HtmlElement =
    label(
      field.label,
      input(
        Classes.of(Class.Field),
        value := state.now().fold("")(dom.write),
        aria.invalid <-- invalid.signal.map(_.contains(field).toString),
        onInput.mapToValue --> { raw =>
          if raw.trim.isEmpty then
            state.set(None)
            invalid.update(_ - field)
          else
            dom.read(raw.trim) match
              case Right(value) => state.set(Some(value)); invalid.update(_ - field)
              case Left(_)      => invalid.update(_ + field)
        }
      ),
      span(
        Classes.of(Class.Status, Class.StatusFailed),
        child.text <-- invalid.signal.map(held => if held.contains(field) then "Enter a signed whole year." else "")
      )
    )

  private def many[T](name: String, state: Var[Vector[T]])(using dom: DomValue[T]): HtmlElement =
    label(
      name,
      textArea(
        Classes.of(Class.Field),
        value := state.now().map(dom.write).mkString("\n"),
        onInput.mapToValue --> (raw => state.set(raw.split('\n').toVector.flatMap(MyLibrary.present[T]).distinct))
      )
    )

object SourceEditor:
  enum Saving derives CanEqual:
    case Ready, Pending

  enum Field derives CanEqual:
    case Title, Year, Venue, Doi, From, To

    def label: String = this match
      case Title => "Title"
      case Year  => "Publication year"
      case Venue => "Venue"
      case Doi   => "DOI"
      case From  => "Period from (negative for BCE)"
      case To    => "Period to"
