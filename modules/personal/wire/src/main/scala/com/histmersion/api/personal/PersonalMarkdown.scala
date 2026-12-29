package com.histmersion
package api.personal

import api.kernel.Markdown
import api.kernel.time.Year
import kernel.boundary.text.Show.shown

object PersonalMarkdown:
  def of[I, O](declared: PersonalOperations[I, O], answer: O): Markdown = declared match
    case PersonalOperations.Bookmarks      => Markdown.lines(bookmarks(answer))
    case PersonalOperations.AddBookmark    => Markdown.lines(Vector(s"bookmarked: ${bookmark(answer)}"))
    case PersonalOperations.EditBookmark   => Markdown.lines(Vector(s"changed: ${bookmark(answer)}"))
    case PersonalOperations.RemoveBookmark => Markdown.lines(Vector(s"removed: ${bookmark(answer)}"))
    case PersonalOperations.Notes          => Markdown.lines(notes(answer))
    case PersonalOperations.ShowNote       => Markdown.lines(note(answer))
    case PersonalOperations.AddNote        => Markdown.lines(Vector(s"written: ${noteLine(answer)}"))
    case PersonalOperations.EditNote       => Markdown.lines(Vector(s"changed: ${noteLine(answer)}"))
    case PersonalOperations.RemoveNote     => Markdown.lines(Vector(s"removed: ${noteLine(answer)}"))
    case PersonalOperations.Reading        => Markdown.lines(reading(answer))
    case PersonalOperations.MarkRead       => Markdown.lines(Vector(readLine(answer)))
    case PersonalOperations.MarkOpened     => Markdown.lines(Vector(readLine(answer)))
    case PersonalOperations.Unread         => Markdown.lines(unread(answer))
    case PersonalOperations.MarkSeen       => Markdown.lines(seen(answer))
    case PersonalOperations.Counters       => Markdown.lines(seen(answer))

  private def seen(counters: Seen.Counters): Vector[String] =
    Vector("**Seen**", "") ++ counters.boards.map { counter =>
      val count = counter.count.fold("")(n => s" · ${n.shown}")
      val fresh = if counter.fresh == Seen.Fresh(literal = true) then " · new" else ""
      s"- ${counter.key.shown}$count: ${counter.seen.fold("not yet")(at => s"seen ${minute(at.shown)}")}$fresh"
    }

  private def reading(found: Vector[ReadMark]): Vector[String] =
    if found.isEmpty then Vector("_Nothing marked._") else found.map(found => s"- ${readLine(found)}")

  private def readLine(found: ReadMark): String =
    val state =
      if found.read == ReadMark.Read(literal = true) then s"read ${found.readAt.fold("")(at => minute(at.shown))}"
      else "not read yet"
    val opened = found.openedAt.fold("")(at => s" · opened ${minute(at.shown)}")
    s"**${found.title.shown}** — ${kind(found.kind)} `${found.id.shown}` · $state$opened"

  private def unread(page: UnreadPage): Vector[String] =
    if page.rows.isEmpty then Vector(s"_Nothing unread here; ${page.total.shown} in all._")
    else
      val skipped = if page.offset == UnreadPage.Offset(0) then "" else s", after the first ${page.offset.shown}"
      Vector(s"**Unread** — ${page.rows.size.toString} of ${page.total.shown}$skipped", "") ++
        page.rows.map(unreadLine)

  private def unreadLine(row: UnreadPage.Row): String =
    val authors = Option.when(row.authors.nonEmpty)(row.authors.map(_.shown).mkString(", "))
    val year = row.year.map(_.shown)
    val details = (Vector(s"${kind(row.kind)} `${row.id.shown}`") ++ authors.toVector ++ year.toVector).mkString(" · ")
    s"- **${row.title.shown}** — $details"

  private def bookmarks(found: Vector[Bookmark]): Vector[String] =
    if found.isEmpty then Vector("_No bookmarks._")
    else Vector(s"**Bookmarks** — ${found.size.toString}", "") ++ found.map(found => s"- ${bookmark(found)}")

  private def bookmark(found: Bookmark): String =
    val label = found.label.map(_.shown).filter(_.trim.nonEmpty)
    val titled = named(found.target).flatMap(_ => label.filter(_ != found.title.shown))
    val name = s"**${label.getOrElse(found.title.shown)}**" + titled.fold("")(_ => s" (${found.title.shown})")
    s"$name — ${target(found.target)} · ${minute(found.createdAt.shown)} · id `${found.id.shown}`"

  private def notes(found: Vector[Note]): Vector[String] =
    if found.isEmpty then Vector("_No notes._")
    else Vector(s"**Notes** — ${found.size.toString}", "") ++ found.map(found => s"- ${noteLine(found)}")

  private def noteLine(found: Note): String =
    s"**${found.title.shown}** — ${target(found.target)} · ${minute(found.updatedAt.shown)} · id `${found.id.shown}`" +
      s"\n  ${excerpt(found.text.shown)}"

  private def note(found: Note): Vector[String] =
    val changed =
      if found.updatedAt == found.createdAt then "" else s", changed ${minute(found.updatedAt.shown)}"
    Vector(
      s"## Note on ${found.title.shown}",
      "",
      s"_${target(found.target)} · written ${minute(found.createdAt.shown)}$changed · id `${found.id.shown}`_",
      "",
      found.text.shown
    )

  private def target(found: Target): String =
    val at = found.lat.zip(found.lon).map((lat, lon) => s"${lat.degrees}, ${lon.degrees}").toVector
    val span = Vector(Year.span(start = found.from, end = found.to)).filter(_.nonEmpty)
    val shape = Vector(kind(found.kind))
    val parts = found.kind match
      case Target.Kind.Point  => shape ++ at ++ span
      case Target.Kind.View   => shape ++ at ++ found.zoom.map(zoom => s"zoom ${zoom.rounded}").toVector ++ span
      case Target.Kind.Period => shape ++ span
      case Target.Kind.Source | Target.Kind.Article | Target.Kind.Event | Target.Kind.Place | Target.Kind.Picture |
          Target.Kind.Goal =>
        named(found).toVector
    parts.mkString(" · ")

  private def named(found: Target): Option[String] = found.kind match
    case Target.Kind.Source | Target.Kind.Article | Target.Kind.Event | Target.Kind.Place | Target.Kind.Picture |
        Target.Kind.Goal =>
      found.id.map(key => s"${kind(found.kind)} `${key.shown}`")
    case Target.Kind.View | Target.Kind.Point | Target.Kind.Period => None

  private def kind(found: Target.Kind): String = found match
    case Target.Kind.Source  => "source"
    case Target.Kind.Article => "article"
    case Target.Kind.Event   => "event"
    case Target.Kind.Place   => "place"
    case Target.Kind.Picture => "picture"
    case Target.Kind.Goal    => "research goal"
    case Target.Kind.View    => "saved view"
    case Target.Kind.Point   => "place on the map"
    case Target.Kind.Period  => "period"

  private def minute(at: String): String = at.take(16).replace('T', ' ')

  private def excerpt(text: String): String =
    val first = text.linesIterator.map(_.trim).find(_.nonEmpty).fold("")(identity)
    if first.length <= 120 then first else first.take(119).trim + "…"
