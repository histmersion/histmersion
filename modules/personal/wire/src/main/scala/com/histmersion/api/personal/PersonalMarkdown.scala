package com.histmersion.api.personal

import com.histmersion.api.kernel.Markdown
import com.histmersion.kernel.boundary.text.Show.shown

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

  private def seen(counters: Seen.Counters): Vector[String] =
    Vector("**Seen**", "") ++ counters.boards.map(counter =>
      s"- ${counter.key.shown}: ${counter.seen.fold("not yet")(at => s"seen ${minute(at.shown)}")}"
    )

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
    val label = found.label.map(_.shown).filter(text => text.trim.nonEmpty && text != found.title.shown)
    val name = label.fold(s"**${found.title.shown}**")(text => s"**$text** (${found.title.shown})")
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
    val key = found.id.map(key => s"${kind(found.kind)} `${key.shown}`")
    val place = found.lat.zip(found.lon).map((lat, lon) => s"${lat.shown}, ${lon.shown}")
    val span = (found.from, found.to) match
      case (Some(from), Some(to)) => Some(s"${from.shown}–${to.shown}")
      case (Some(from), None)     => Some(s"from ${from.shown}")
      case (None, Some(to))       => Some(s"until ${to.shown}")
      case (None, None)           => None
    (key.toVector ++ Option.when(key.isEmpty)(kind(found.kind)).toVector ++ place.toVector ++ span.toVector)
      .mkString(" · ")

  private def kind(found: Target.Kind): String = found match
    case Target.Kind.Source  => "source"
    case Target.Kind.Article => "article"
    case Target.Kind.Event   => "event"
    case Target.Kind.Place   => "place"
    case Target.Kind.Picture => "picture"
    case Target.Kind.Goal    => "goal"
    case Target.Kind.View    => "view"
    case Target.Kind.Point   => "point"
    case Target.Kind.Period  => "period"

  private def minute(at: String): String = at.take(16).replace('T', ' ')

  private def excerpt(text: String): String =
    val first = text.linesIterator.map(_.trim).find(_.nonEmpty).fold("")(identity)
    if first.length <= 120 then first else first.take(119).trim + "…"
