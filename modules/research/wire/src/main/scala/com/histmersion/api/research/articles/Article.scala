package com.histmersion
package api.research.articles

import api.kernel.Markdown
import api.kernel.creator.Creation
import api.kernel.time.Year
import api.library.Citekey
import api.library.formatting.{FormatIssue, FormatMarkdown}
import api.library.sources.Source as WireSource
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.{writeToString, JsonValueCodec}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.{Locale, UUID}

object Article:
  type Title = Title.T
  object Title extends Newtype[String, Pure]

  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]

  type Body = Body.T
  object Body extends Newtype[String, Pure]:
    def withoutSources(body: Body): Body = carry(Shown.withoutSources(unwrap(body)))

  type Summary = Summary.T
  object Summary extends Newtype[String, Pure]

  type Tag = Tag.T
  object Tag extends Newtype[String, Pure]

  type Region = Region.T
  object Region extends Newtype[String, Pure]

  type Uid = Uid.T
  object Uid extends Newtype[UUID, Pure]

  type At = At.T
  object At extends Newtype[Instant, Pure]

  type Strict = Strict.T
  object Strict extends Newtype[Boolean, Pure]

  type Brief = Brief.T
  object Brief extends Newtype[Boolean, Pure]

  enum Part derives CanEqual:
    case Body, Summary, Coverage, Cited, Backlinks

  type Parts = Parts.T
  object Parts extends Newtype[String, Pure]:
    def words(parts: Parts): Vector[Part] =
      unwrap(parts)
        .split(',')
        .toVector
        .map(_.trim.toLowerCase(Locale.ROOT))
        .flatMap {
          case "body"      => Some(Part.Body)
          case "summary"   => Some(Part.Summary)
          case "coverage"  => Some(Part.Coverage)
          case "cited"     => Some(Part.Cited)
          case "backlinks" => Some(Part.Backlinks)
          case _           => None
        }

  final case class Row(
      slug: Slug,
      title: Title,
      kind: Kind,
      body: Body,
      summary: Option[Summary],
      tags: Vector[Tag],
      regions: Vector[Region],
      periodStart: Option[Year],
      periodEnd: Option[Year],
      updatedAt: At,
      uid: Uid,
      creator: Creation,
      createdAt: Option[At]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Cited(
      citekey: Citekey,
      title: Option[WireSource.Title],
      year: Option[Year],
      status: Option[WireSource.Status],
      authors: Vector[WireSource.Author],
      doi: Option[WireSource.Doi]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Shown(
      article: Row,
      backlinks: Vector[Backlink],
      sourcesCited: Vector[Cited],
      formatting: Vector[FormatIssue],
      coverage: Option[Coverage]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Shown:
    def markdown(shown: Shown): Markdown = Markdown.lines(Vector(full(shown)))

    def markdown(shown: Shown, parts: Option[Parts]): Markdown =
      parts.fold(markdown(shown))(asked => Markdown.lines(Vector(selected(shown, Parts.words(asked)))))

    private def full(shown: Shown): String =
      val row = shown.article
      val head = headed(row)
      val footer = cited(shown.sourcesCited, Teaser.Whole)
      val trimmed = if footer.isEmpty then head else withoutSources(head)
      val created = s"\n\n_${row.creator.line(row.createdAt.map(_.shown))}_"
      val covered = shown.coverage.fold("")(coverage => s"\n\n${Coverage.sections(coverage).shown}")
      trimmed + created + covered + backlinks(shown.backlinks, Teaser.Whole) + footer +
        FormatMarkdown.notice(shown.formatting).shown

    private def selected(shown: Shown, parts: Vector[Part]): String =
      val row = shown.article
      val summary = Option
        .when(parts.contains(Part.Summary))(row.summary.map(_.shown.trim).filter(_.nonEmpty))
        .flatten
        .map(found => s"_${stripped(found).take(teaser)}_")
      val body = Option.when(parts.contains(Part.Body))(headed(row))
      val coverage = Option.when(parts.contains(Part.Coverage))(shown.coverage).flatten.map(Coverage.sections(_).shown)
      val linked =
        Option.when(parts.contains(Part.Backlinks))(backlinks(shown.backlinks, Teaser.Cut)).filter(_.nonEmpty)
      val sourced = Option.when(parts.contains(Part.Cited))(cited(shown.sourcesCited, Teaser.Cut)).filter(_.nonEmpty)
      val fields = Vector(
        Option.when(parts.contains(Part.Body))(FormatIssue.Field.Body),
        Option.when(parts.contains(Part.Summary))(FormatIssue.Field.Summary)
      ).flatten
      val issues = shown.formatting.filter(issue =>
        fields.contains(if issue.field == FormatIssue.Field.Summary then FormatIssue.Field.Summary
        else FormatIssue.Field.Body)
      )
      val notice = Option.when(issues.nonEmpty)(FormatMarkdown.notice(issues).shown.trim)
      val result = Vector(summary, body, coverage, linked, sourced, notice).flatten
      if result.isEmpty then s"# ${row.title.shown}\n\n_(no parts selected)_" else result.mkString("\n\n")

    private def headed(row: Row): String =
      val body = row.body.shown.trim
      val line = meta(row)
      if !titled(body) then s"# ${row.title.shown}\n\n" + (if line.isEmpty then "" else s"$line\n\n") + body
      else if line.isEmpty then body
      else
        body.indexOf('\n') match
          case -1    => s"$body\n\n$line"
          case first => s"${body.take(first)}\n\n$line${body.drop(first)}"

    private def teaser: Int = 200

    private enum Teaser derives CanEqual:
      case Whole, Cut

    private def teased(text: String, teaser: Teaser): String = teaser match
      case Teaser.Whole => text
      case Teaser.Cut   => stripped(text).take(this.teaser)

    private def stripped(text: String): String =
      text
        .replaceAll("""\[\[([^\]|]+)\|([^\]]+)\]\]""", "$2")
        .replaceAll("""\[\[([^\]]+)\]\]""", "$1")
        .replaceAll("""\[([^\]]+)\]\([^)]+\)""", "$1")
        .replaceAll("""[*_]{1,2}""", "")
        .replaceAll("`", "")

    private def titled(body: String): Boolean =
      body.linesIterator
        .map(_.trim)
        .find(_.nonEmpty)
        .exists(line => line.startsWith("# ") && line.drop(2).trim.nonEmpty)

    private def meta(row: Row): String =
      val parts = Vector(
        row.kind.shown.trim.replace("_", " "),
        chips(row.regions.map(_.shown), "place"),
        Year.span(start = row.periodStart, end = row.periodEnd).trim,
        chips(row.tags.map(_.shown), "tag")
      ).filter(_.nonEmpty)
      if parts.isEmpty then "" else s"_${parts.mkString(" · ")}_"

    private def chips(values: Vector[String], key: String): String =
      values
        .filter(_.nonEmpty)
        .map(value => s"[${value.replace("_", " ").replace("[", "\\[").replace("]", "\\]")}](/#$key=${encoded(value)})")
        .mkString(", ")

    private def encoded(value: String): String =
      value
        .getBytes(StandardCharsets.UTF_8)
        .map { byte =>
          val unsigned = byte & 0xff
          val char = unsigned.toChar
          if unsigned < 0x80 && (char.isLetterOrDigit || ".-*_".contains(char)) then char.toString
          else "%" + (if unsigned < 0x10 then "0" else "") + Integer.toHexString(unsigned).toUpperCase(Locale.ROOT)
        }
        .mkString

    private[Article] def withoutSources(head: String): String =
      val heading = """^#{1,6}\s*(sources\b.*|references|bibliography|works cited)\s*$""".r
      val lines = head.linesIterator.toVector
      lines.lastIndexWhere(line => heading.matches(line.trim.toLowerCase(Locale.ROOT))) match
        case -1    => head
        case found =>
          val rest = lines.drop(found + 1).map(_.trim).filter(_.nonEmpty)
          val listed = rest.forall(line =>
            line.startsWith("-") || line.startsWith("*") || line.startsWith("[[") || line.startsWith("1.")
          )
          if listed then lines.take(found).mkString("\n").stripTrailing else head

    private def backlinks(rows: Vector[Backlink], teaser: Teaser): String =
      if rows.isEmpty then ""
      else
        val items = rows.map(row => s"- [[${row.id.shown}]] — ${teased(row.title.shown, teaser)}")
        s"\n\n## Backlinks (${rows.size.toString})\n\n${items.mkString("\n")}"

    private def cited(rows: Vector[Cited], teaser: Teaser): String =
      if rows.isEmpty then ""
      else
        val items = rows.map { row =>
          val title = row.title.fold("_(not in the corpus)_")(found => s"_${teased(found.shown, teaser)}_")
          val byline = Vector(authors(row.authors.map(_.shown)), row.year.fold("")(_.shown)).filter(_.nonEmpty)
          val status = row.status.fold("")(found => s"**${word(found)}**")
          s"- [[${row.citekey.shown}]] — ${(Vector(byline.mkString(" "), title, status).filter(_.nonEmpty)).mkString(" · ")}"
        }
        s"\n\n## Sources cited (${rows.size.toString})\n\n${items.mkString("\n")}"

    private def authors(names: Vector[String]): String =
      val surnames = names.map(_.trim).filter(_.nonEmpty).map { name =>
        if name.contains(",") then name.takeWhile(_ != ',').trim else name.split("\\s+").lastOption.getOrElse(name)
      }
      surnames.headOption.fold("")(first =>
        surnames.size match
          case 1 => first
          case 2 => surnames.mkString(" & ")
          case _ => s"$first et al."
      )

    private def word[E](value: E)(using codec: JsonValueCodec[E]): String =
      writeToString(value).stripPrefix("\"").stripSuffix("\"")

  final case class Version(
      id: Version.Id,
      slug: Slug,
      summary: Option[Summary],
      updatedAt: At,
      createdAt: At,
      wordCount: Version.WordCount
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Version:
    type Id = Id.T
    object Id extends Newtype[Long, Pure]

    type WordCount = WordCount.T
    object WordCount extends Newtype[Int, Pure]

    final case class Full(id: Id, slug: Slug, body: Body, summary: Option[Summary], updatedAt: At, createdAt: At)
        derives KindlingsJsonValueCodec,
          KindlingsSchema

    def markdown(asked: Slug, listed: Vector[Version]): Markdown =
      if listed.isEmpty then Markdown.lines(Vector(s"_No versions recorded for **${asked.shown}**._"))
      else
        val items = listed.map { version =>
          val summary = version.summary.fold("")(found => s" — ${previewed(found.shown, 120)}")
          s"- **${version.id.shown}** · ${version.updatedAt.shown} · ${words(version.wordCount)}$summary"
        }
        Markdown.lines(Vector(s"### ${listed.size.toString} version(s) of ${asked.shown}", "") ++ items)

    def markdown(full: Full): Markdown =
      val summary = full.summary.fold("")(found => s"\n\n_${previewed(found.shown, 200)}_")
      Markdown.lines(
        Vector(
          s"### Version ${full.id.shown} of ${full.slug.shown}\n\n" +
            s"_saved ${full.updatedAt.shown}, archived ${full.createdAt.shown}_$summary\n\n---\n\n${full.body.shown}"
        )
      )

    private def words(count: WordCount): String = if count == WordCount(1) then "1 word" else s"${count.shown} words"

    private def previewed(text: String, most: Int): String =
      text.substring(0, text.offsetByCodePoints(0, most.min(text.codePointCount(0, text.length))))

  final case class Renamed(entity: Renamed.Entity, from: Slug, to: Slug, rewritten: Vector[Slug])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Renamed:
    enum Entity derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
      @named("article") case Article

    def markdown(renamed: Renamed): Markdown =
      val links =
        if renamed.rewritten.isEmpty then ""
        else s" Links rewritten in ${renamed.rewritten.map(slug => s"`${slug.shown}`").mkString(", ")}."
      Markdown.lines(
        Vector(
          s"**Article renamed** `${renamed.from.shown}` → `${renamed.to.shown}`; the old label stays an alias — " +
            s"reads and writes naming it go to `${renamed.to.shown}`.$links"
        )
      )

  final case class Deleted(slug: Slug, deleted: Deleted.Done) derives KindlingsJsonValueCodec, KindlingsSchema

  object Deleted:
    type Done = Done.T
    object Done extends Newtype[Boolean, Pure]

    def markdown(deleted: Deleted): Markdown = Markdown.lines(Vector(s"deleted ${deleted.slug.shown}"))

  export Asked.{Import, Patch, Put, Rename}

  object Asked:
    import kernel.boundary.json.WireConfig.Strict.given

    final case class Import(
        text: Import.Text,
        slug: Option[Slug],
        kind: Option[Kind],
        mtime: Option[Import.Mtime],
        force: Option[Import.Force],
        strict: Option[Strict],
        createdBy: Option[Creation.By],
        via: Option[Creation.Via]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema

    object Import:
      type Text = Text.T
      object Text extends Newtype[String, Pure]

      type Mtime = Mtime.T
      object Mtime extends Newtype[Long, Pure]

      type Force = Force.T
      object Force extends Newtype[Boolean, Pure]

      final case class Placement(slug: Slug, kind: Kind) derives KindlingsJsonValueCodec, KindlingsSchema

      final case class Result(
          imported: Result.Count,
          failed: Vector[Result.Failure],
          edgesResolved: Result.Count,
          skipped: Vector[Slug]
      ) derives KindlingsJsonValueCodec,
            KindlingsSchema

      object Result:
        type Count = Count.T
        object Count extends Newtype[Int, Pure]

        type Failure = Failure.T
        object Failure extends Newtype[String, Pure]

        def markdown(result: Result): Markdown =
          Markdown.lines(
            Vector(
              s"Imported: ${result.imported.shown}; skipped: ${result.skipped.size.toString}; failed: ${result.failed.size.toString}"
            )
          )

    final case class Rename(to: Slug) derives KindlingsJsonValueCodec, KindlingsSchema

    final case class Put(
        title: Title,
        kind: Kind,
        body: Body,
        summary: Option[Summary],
        tags: Option[Vector[Tag]],
        regions: Option[Vector[Region]],
        periodStart: Option[Year],
        periodEnd: Option[Year],
        filter: Option[Put.Filter],
        reasons: Option[Vector[Put.Reason]],
        createdBy: Option[Creation.By],
        via: Option[Creation.Via]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema

    object Put:
      final case class Filter(
          query: Option[Coverage.Filter.Query],
          topics: Option[Vector[Coverage.Filter.Topic]],
          tags: Option[Vector[Coverage.Filter.Tag]],
          status: Option[Vector[Coverage.Filter.Status]],
          places: Option[Vector[Coverage.Filter.Place]],
          authors: Option[Vector[Coverage.Filter.Author]],
          from: Option[Year],
          to: Option[Year],
          extraQueries: Option[Vector[Coverage.Filter.Query]]
      ) derives KindlingsJsonValueCodec,
            KindlingsSchema

      final case class Reason(citekey: Citekey, reason: Coverage.Rationale)
          derives KindlingsJsonValueCodec,
            KindlingsSchema

    final case class Patch(
        title: Option[Title],
        summary: Option[Summary],
        body: Option[Body],
        append: Option[Patch.Append],
        section: Option[Patch.Section],
        tags: Option[Patch.Tags],
        regions: Option[Vector[Region]],
        period: Option[Patch.Span],
        kind: Option[Kind],
        ifUpdatedAt: Option[At],
        filter: Option[Put.Filter],
        reasons: Option[Vector[Put.Reason]],
        critiqueReasons: Option[Vector[Patch.Critique]],
        createdBy: Option[Creation.By],
        via: Option[Creation.Via]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema

    object Patch:
      type Append = Append.T
      object Append extends Newtype[String, Pure]

      type Section = Section.T
      object Section extends Newtype[String, Pure]

      final case class Tags(add: Option[Vector[Tag]], remove: Option[Vector[Tag]], replace: Option[Vector[Tag]])
          derives KindlingsJsonValueCodec,
            KindlingsSchema

      final case class Span(start: Year, end: Year) derives KindlingsJsonValueCodec, KindlingsSchema

      final case class Critique(src: Citekey, dst: Citekey, reason: Coverage.Rationale, by: Option[Coverage.Setter])
          derives KindlingsJsonValueCodec,
            KindlingsSchema
