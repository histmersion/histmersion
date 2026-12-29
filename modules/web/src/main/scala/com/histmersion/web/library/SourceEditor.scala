package com.histmersion
package web.library

import api.kernel.operation.Permission
import api.kernel.problem.{Error, Outcome}
import api.kernel.style.Class
import api.kernel.time.Year
import api.library.{Citekey, LibraryOperations}
import api.library.sources.{Patch, Source}
import api.library.search.Facet
import api.settings.instance.{InstanceOperations, UiConfig}
import kernel.boundary.dom.DomValue
import web.explore.{Delay, Filter}
import web.kernel.entitlement.Allowed
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.widgets.{ChipInput, StatusBadge}
import web.windows.WindowKey

import com.raquo.laminar.api.L.*
import hearth.kindlings.optics.syntax.*

final class SourceEditor(
    source: Source.Detail,
    reading: Allowed[Permission.LibraryRead],
    writing: Allowed[Permission.LibraryWrite],
    transport: Fetcher,
    open: WindowKey => Unit,
    named: (WindowKey, WindowKey.Caption) => Unit = (_, _) => (),
    saved: Citekey => Unit = _ => ()
):
  private val saving: Request[(Citekey, Patch, Source.Strict), Source.Shown] =
    Request.of(LibraryOperations, LibraryOperations.PatchSource, transport)(using writing)
  private val loading: Request[(Citekey, Source.WithBody), Source.Shown] =
    Request.of(LibraryOperations, LibraryOperations.ShowSource, transport)(using reading)
  private val original: Var[Source.Detail] = Var(source)
  private val draft: Var[SourceEditor.Draft] = Var(SourceEditor.Draft.of(source))
  private val errors: Var[Vector[(SourceEditor.Field, String)]] = Var(Vector.empty)
  private val notice: Var[Option[String]] = Var(None)
  private val config: Request[Unit, UiConfig] =
    Request.bootstrap(InstanceOperations, InstanceOperations.Config, transport)

  def element: HtmlElement = div(
    Classes.of(Class.ToolPane),
    saving.state --> {
      case Loaded.Ready(shown) =>
        showing(shown.source, Some("Saved."))
        saved(source.citekey)
      case Loaded.Failed(error) =>
        errors.set(Vector(SourceEditor.Field.Form -> SourceEditor.refusal(error)))
        if error.outcome == Outcome.Conflict then loading.run((source.citekey, Source.WithBody(literal = false)))
      case Loaded.Unreachable(_) => errors.set(Vector(SourceEditor.Field.Form -> "The server does not answer."))
      case Loaded.Garbled => errors.set(Vector(SourceEditor.Field.Form -> "The server's answer could not be read."))
      case Loaded.Idle | Loaded.Loading(_) => ()
    },
    loading.state --> {
      case Loaded.Ready(shown) => showing(shown.source, None)
      case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
    },
    form(
      Classes.of(Class.LibraryEditor),
      onSubmit.preventDefault --> (_ => save()),
      p(
        Classes.of(Class.Muted),
        "Editing ",
        a(
          href := ReadingPane.path(source.citekey),
          LibraryPage.written(source.citekey),
          onClick.preventDefault --> (_ => open(WindowKey.Source(source.citekey)))
        ),
        " — only what you change is sent."
      ),
      field("title", SourceEditor.Field.Title, text(_.title, (d, v) => d.modify(_.title).setTo(v))),
      chips(
        SourceEditor.Field.Authors,
        SourceEditor.Labelled(Facet.Field("authors"), caption = "authors", hint = "add an author…"),
        _.authors,
        (d, v) => d.modify(_.authors).setTo(v)
      ),
      div(
        Classes.of(Class.FormPair),
        field("year", SourceEditor.Field.Year, text(_.year, (d, v) => d.modify(_.year).setTo(v), "e.g. 2007")),
        field(
          "status",
          SourceEditor.Field.Status,
          select(
            Classes.of(Class.Field),
            controlled(
              value <-- draft.signal.map(shown => StatusBadge.wire(shown.status)),
              onChange.mapToValue --> (raw => StatusBadge.read(raw).foreach(s => edit(_.modify(_.status).setTo(s))))
            ),
            Source.Status.values.toVector.map(each => option(value := StatusBadge.wire(each), StatusBadge.label(each)))
          )
        )
      ),
      field("venue", SourceEditor.Field.Venue, text(_.venue, (d, v) => d.modify(_.venue).setTo(v))),
      field("DOI", SourceEditor.Field.Doi, text(_.doi, (d, v) => d.modify(_.doi).setTo(v), "10.…")),
      chips(
        SourceEditor.Field.Topics,
        SourceEditor.Labelled(Facet.Field("topics"), caption = "topics", hint = "add a topic…"),
        _.topics,
        (d, v) => d.modify(_.topics).setTo(v)
      ),
      chips(
        SourceEditor.Field.Regions,
        SourceEditor.Labelled(Facet.Field("places"), caption = "regions", hint = "add a region…"),
        _.regions,
        (d, v) => d.modify(_.regions).setTo(v)
      ),
      chips(
        SourceEditor.Field.Tags,
        SourceEditor.Labelled(Facet.Field("tags"), caption = "tags", hint = "add a tag…"),
        _.tags,
        (d, v) => d.modify(_.tags).setTo(v)
      ),
      div(
        Classes.of(Class.FormField),
        span(
          Classes.of(Class.FieldLabel),
          "the period it is about ",
          span(Classes.of(Class.Muted), "(BCE years: 1300 BCE or -1300)")
        ),
        div(
          Classes.of(Class.FormPair),
          label(
            "from",
            text(_.from, (d, v) => d.modify(_.from).setTo(v), "e.g. 1300 BCE"),
            echo(_.from)
          ),
          label(
            "to",
            text(_.to, (d, v) => d.modify(_.to).setTo(v), "e.g. 1100 BCE"),
            echo(_.to)
          )
        ),
        refused(SourceEditor.Field.Period)
      ),
      field(
        "summary",
        SourceEditor.Field.Summary,
        area(_.summary, (d, v) => d.modify(_.summary).setTo(v))
      ),
      field("notes", SourceEditor.Field.Notes, area(_.notes, (d, v) => d.modify(_.notes).setTo(v))),
      refused(SourceEditor.Field.Form),
      child.maybe <-- notice.signal.map(_.map(said => p(Classes.of(Class.FormOk), role := "status", said))),
      div(
        Classes.of(Class.FormActions),
        button(
          typ := "submit",
          Classes.of(Class.Btn, Class.BtnPrimary),
          disabled <-- saving.state.map(SourceEditor.busy),
          child.text <-- saving.state.map(state => if SourceEditor.busy(state) then "saving…" else "save")
        ),
        button(
          typ := "button",
          Classes.of(Class.Btn),
          "revert",
          onClick --> { _ =>
            draft.set(SourceEditor.Draft.of(original.now()))
            errors.set(Vector.empty)
            notice.set(None)
          }
        )
      )
    ),
    onMountCallback { _ =>
      caption(source)
      config.run(())
    }
  )

  private def showing(current: Source.Detail, said: Option[String]): Unit =
    original.set(current)
    draft.set(SourceEditor.Draft.of(current))
    notice.set(said)
    caption(current)

  private def caption(current: Source.Detail): Unit =
    MyLibrary
      .present[WindowKey.Caption](s"Edit · ${LibraryPage.written(current.title)}")
      .foreach(named(WindowKey.EditSource(current.citekey), _))

  private def save(): Unit =
    SourceEditor.changes(original.now(), draft.now()) match
      case Left(found) =>
        errors.set(found)
        notice.set(None)
      case Right(None) =>
        errors.set(Vector.empty)
        notice.set(Some("Nothing changed."))
      case Right(Some(patch)) =>
        errors.set(Vector.empty)
        notice.set(None)
        saving.run((source.citekey, patch, Source.Strict(literal = false)))

  private def edit(change: SourceEditor.Draft => SourceEditor.Draft): Unit = draft.update(change)

  private def field(name: String, which: SourceEditor.Field, control: HtmlElement): HtmlElement =
    div(Classes.of(Class.FormField), label(name, control), refused(which))

  private def refused(which: SourceEditor.Field): Modifier[HtmlElement] =
    child.maybe <-- errors.signal.map(
      _.collectFirst { case (`which`, said) => div(Classes.of(Class.FieldError), role := "alert", said) }
    )

  private def text(
      get: SourceEditor.Draft => String,
      set: (SourceEditor.Draft, String) => SourceEditor.Draft,
      hint: String = ""
  ): HtmlElement =
    input(
      typ := "text",
      Classes.of(Class.Field),
      placeholder := hint,
      controlled(value <-- draft.signal.map(get), onInput.mapToValue --> (raw => edit(set(_, raw))))
    )

  private def chips(
      which: SourceEditor.Field,
      labelled: SourceEditor.Labelled,
      get: SourceEditor.Draft => String,
      set: (SourceEditor.Draft, String) => SourceEditor.Draft
  ): HtmlElement =
    div(
      Classes.of(Class.FormField),
      span(Classes.of(Class.FieldLabel), labelled.caption),
      child <-- config.state
        .map(_.shown.map(settings => Delay.configured(settings.debounce.suggestMs)))
        .distinct
        .map {
          case None        => p(Classes.of(Class.Muted), "Loading…")
          case Some(delay) =>
            ChipInput(
              transport,
              ChipInput.Look(
                field = labelled.facet,
                caption = labelled.caption,
                placeholder = labelled.hint,
                scope = Filter.none.asked(limit = None, offset = None)
              ),
              delay,
              draft.signal.map(shown => SourceEditor.entries(get(shown))),
              entries => edit(set(_, SourceEditor.joined(entries)))
            )(using reading).element
        },
      refused(which)
    )

  private def area(get: SourceEditor.Draft => String, set: (SourceEditor.Draft, String) => SourceEditor.Draft) =
    textArea(
      Classes.of(Class.Field),
      rows := 5,
      controlled(value <-- draft.signal.map(get), onInput.mapToValue --> (raw => edit(set(_, raw))))
    )

  private def echo(get: SourceEditor.Draft => String): HtmlElement =
    span(
      Classes.of(Class.YearEcho, Class.Muted),
      child.text <-- draft.signal.map(shown => SourceEditor.echo(get(shown)))
    )

object SourceEditor:
  final case class Labelled(facet: Facet.Field, caption: String, hint: String)

  def entries(typed: String): Vector[ChipInput.Entry] = typed.split('\n').toVector.flatMap(ChipInput.Entry.typed)

  def joined(entries: Vector[ChipInput.Entry]): String = entries.map(ChipInput.written(_)).mkString("\n")
  final case class Draft(
      title: String,
      authors: String,
      year: String,
      venue: String,
      doi: String,
      status: Source.Status,
      topics: String,
      regions: String,
      tags: String,
      from: String,
      to: String,
      summary: String,
      notes: String
  )

  object Draft:
    def of(source: Source.Detail): Draft = Draft(
      title = LibraryPage.written(source.title),
      authors = source.authors.map(LibraryPage.written(_)).mkString("\n"),
      year = source.year.fold("")(LibraryPage.written(_)),
      venue = source.venue.fold("")(LibraryPage.written(_)),
      doi = source.doi.fold("")(LibraryPage.written(_)),
      status = source.status,
      topics = source.topics.map(LibraryPage.written(_)).mkString("\n"),
      regions = source.regions.map(LibraryPage.written(_)).mkString("\n"),
      tags = source.tags.map(LibraryPage.written(_)).mkString("\n"),
      from = source.periodStart.fold("")(_.reckoned),
      to = source.periodEnd.fold("")(_.reckoned),
      summary = source.summary.fold("")(LibraryPage.written(_)),
      notes = source.notes.fold("")(LibraryPage.written(_))
    )

  enum Field derives CanEqual:
    case Title, Authors, Year, Venue, Doi, Status, Topics, Regions, Tags, Period, Summary, Notes, Form

  def conflict: String =
    "Someone else changed this source after you opened it. The form now shows the current version — " +
      "make your change again and save."

  def refusal(error: Error): String =
    if error.outcome == Outcome.Conflict then conflict
    else error.problems.toVector.map(problem => LibraryPage.written(problem.text)).mkString("; ")

  def busy(state: Loaded[Source.Shown]): Boolean = state match
    case Loaded.Loading(_)                                                                         => true
    case Loaded.Idle | Loaded.Ready(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => false

  def echo(typed: String): String =
    if typed.trim.isEmpty then ""
    else Filter.typedYear(typed).fold("not a year")(year => s"= ${year.reckoned}")

  def changes(original: Source.Detail, draft: Draft): Either[Vector[(Field, String)], Option[Patch]] =
    val found = Vector.newBuilder[(Field, String)]
    def cannotClear(what: String): String =
      s"$what cannot be removed here, only changed — the patch leaves an omitted value alone"
    def listed[T: DomValue](typed: String): Vector[T] =
      typed.split('\n').toVector.flatMap(MyLibrary.present[T]).distinct
    def optional[T](typed: String, was: Option[T], field: Field, what: String)(using
        dom: DomValue[T]
    ): Option[Option[T]] =
      if typed.trim.isEmpty then Option.when(was.isDefined)(None)
      else
        dom.read(typed.trim) match
          case Right(value) => Option.when(!was.contains(value))(Some(value))
          case Left(_)      =>
            found += field -> s"'${typed.trim}' is not $what"
            None
    def kept[T](typed: String, was: Option[T], field: Field, what: String)(using dom: DomValue[T]): Option[T] =
      if typed.trim.isEmpty then
        if was.isDefined then found += field -> cannotClear(what)
        None
      else MyLibrary.present[T](typed).filterNot(was.contains)

    val title =
      if draft.title.trim.isEmpty then
        found += Field.Title -> "a source needs a title"
        None
      else MyLibrary.present[Source.Title](draft.title).filter(_ != original.title)
    val authors = Some(listed[Source.Author](draft.authors)).filter(_ != original.authors)
    val year =
      optional(typed = draft.year, was = original.year, field = Field.Year, what = "a publication year (e.g. 2007)")
    val venue = optional(typed = draft.venue, was = original.venue, field = Field.Venue, what = "a venue")
    val doi = optional(typed = draft.doi, was = original.doi, field = Field.Doi, what = "a DOI (10.…/…)")
    val status = Option.when(draft.status != original.status)(draft.status)
    val summary = kept(typed = draft.summary, was = original.summary, field = Field.Summary, what = "the summary")
    val notes = kept(typed = draft.notes, was = original.notes, field = Field.Notes, what = "the notes")
    val topics = Some(listed[Source.Topic](draft.topics)).filter(_ != original.topics)
    val regions = Some(listed[Source.Region](draft.regions)).filter(_ != original.regions)
    val tagged = listed[Source.Tag](draft.tags)
    val tags = Option.when(tagged.toSet != original.tags.toSet)(
      Patch.Tags(
        add = Some(tagged.filterNot(original.tags.contains)).filter(_.nonEmpty),
        remove = Some(original.tags.filterNot(tagged.contains)).filter(_.nonEmpty),
        replace = None
      )
    )
    val period = (draft.from.trim, draft.to.trim) match
      case ("", "")          => Option.when(original.periodStart.isDefined || original.periodEnd.isDefined)(None)
      case ("", _) | (_, "") =>
        found += Field.Period -> "give both the start and the end of the period"
        None
      case (start, end) =>
        (Filter.typedYear(start), Filter.typedYear(end)) match
          case (Some(first), Some(last)) =>
            Option.when(!(original.periodStart.contains(first) && original.periodEnd.contains(last)))(
              Some(Patch.Span(start = first, end = last))
            )
          case (None, _) =>
            found += Field.Period -> s"'$start' is not a year"
            None
          case (_, None) =>
            found += Field.Period -> s"'$end' is not a year"
            None

    val problems = found.result()
    if problems.nonEmpty then Left(problems)
    else
      val metadata = Patch.Metadata(
        title = title.map(Some(_)),
        authors = authors.map(Some(_)),
        year = year,
        venue = venue,
        doi = doi,
        status = status.map(Some(_)),
        provenance = None,
        calibreId = None,
        clear = None
      )
      val changedMetadata =
        Option.when(Vector(title, authors, year, venue, doi, status).exists(_.isDefined))(metadata)
      val anything = changedMetadata.isDefined ||
        Vector(summary, notes, topics, regions, tags, period).exists(_.isDefined)
      Right(
        Option.when(anything)(
          Patch(
            metadata = changedMetadata,
            summary = summary,
            body = None,
            notes = notes,
            topics = topics,
            regions = regions.map(Some(_)),
            period = period,
            tags = tags,
            findings = None,
            edges = None,
            ifUpdatedAt = Some(original.updatedAt),
            createdBy = None,
            via = None
          )
        )
      )
