package com.histmersion.domain.research.articles

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.sources.Source
import com.histmersion.kernel.Newtype
import com.histmersion.util.identity.{Origin, Record}
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import java.time.{Clock, Instant}
import java.time.temporal.ChronoUnit
import java.util.Locale
import scala.annotation.tailrec
import scala.util.matching.Regex

final case class Article(
    slug: Slug,
    uid: Id[Record],
    title: Article.Title,
    kind: Article.Kind,
    body: Article.Body,
    summary: Option[Article.Summary],
    tags: Vector[Article.Tag],
    regions: Vector[Article.Region],
    period: Option[Period],
    filter: Option[Article.Filter],
    reasons: Map[Article.Target, Article.Rationale],
    creator: Creator,
    origin: Id[Origin],
    created: Option[Article.Time],
    updated: Article.Time
)

object Article:
  type Title = Title.T
  object Title extends Newtype[String, Pure]:
    def listed: Ordering[Title] = Ordering.fromLessThan((one, other) => before(unwrap(one), unwrap(other)))

    private def before(one: String, other: String): Boolean =
      @tailrec
      def from(at: Int): Boolean =
        if at >= one.length || at >= other.length then one.length - at < other.length - at
        else if one.charAt(at) == other.charAt(at) then from(at + 1)
        else one.codePointAt(at) < other.codePointAt(at)
      from(0)

  type Body = Body.T
  object Body extends Newtype[String, Pure]:
    private def link: Regex = """(!?)\\?\[\\?\[([^\[\]\n]+?)\\?\]\\?\]""".r
    private def slugShaped: Regex = "[a-z0-9][a-z0-9_.-]*".r
    private def listItem: Regex = "([-*+]|\\d+[.)])\\s+.*".r
    private def fence: String = "```"

    def joined(parts: Vector[Body]): Body = carry(parts.map(unwrap).mkString)

    extension (body: Body)
      def targets: Vector[Target] =
        link
          .findAllMatchIn(unwrap(body))
          .filter(found => Option(found.group(1)).forall(_.isEmpty))
          .flatMap(found => Option(found.group(2)).flatMap(normalised))
          .toVector
          .distinct

      def withoutNotUsed: Body =
        val lines = unwrap(body).split("\n", -1).toVector
        notUsed(lines) match
          case None             => body
          case Some((from, to)) => carry((lines.take(from) ++ lines.drop(to)).mkString("\n"))

      def paragraphs: Vector[Paragraph] =
        val lines = unwrap(body).replace("\r\n", "\n").split("\n", -1).toVector
        val skipped = notUsed(lines).fold(Set.empty[Int])((from, to) => (from until to).toSet)
        def paragraph(first: Int, last: Int, text: String): Paragraph =
          Paragraph(first = Paragraph.Line.at(first), last = Paragraph.Line.at(last), text = carry(text))
        @tailrec
        def loop(
            index: Int,
            fenced: Boolean,
            first: Int,
            open: Vector[String],
            done: Vector[Paragraph]
        ): Vector[Paragraph] =
          def closed: Vector[Paragraph] =
            val text = open.mkString(" ").trim
            if text.isEmpty then done else done :+ paragraph(first = first, last = first + open.size - 1, text = text)
          if index >= lines.size then closed
          else
            val line = lines(index).trim
            val next = index + 1
            val none = Vector.empty[String]
            val (fencing, start, kept, finished) =
              if skipped.contains(index) then (fenced, next, none, closed)
              else if line.startsWith(fence) then (!fenced, next, none, closed)
              else if fenced then (fenced, next, open, done)
              else if line.isEmpty || line.startsWith("#") then (fenced, next, none, closed)
              else if line.startsWith("|") then
                (fenced, next, none, closed :+ paragraph(first = index, last = index, text = line))
              else if listItem.matches(line) then (fenced, index, Vector(line), closed)
              else if open.isEmpty then (fenced, index, Vector(line), done)
              else (fenced, first, open :+ line, done)
            loop(index = next, fenced = fencing, first = start, open = kept, done = finished)
        loop(index = 0, fenced = false, first = 0, open = Vector.empty, done = Vector.empty)

      def citing(paragraph: Paragraph, citekeys: Vector[Citekey]): Option[Body] =
        val text = unwrap(body)
        val crlf = text.contains("\r\n")
        val lines = text.replace("\r\n", "\n").split("\n", -1).toVector
        val first = Paragraph.Line.index(paragraph.first)
        val last = Paragraph.Line.index(paragraph.last).min(lines.size - 1)
        (last to first by -1).find(index => lines(index).contains("]]")).map { index =>
          val line = lines(index)
          val at = line.lastIndexOf("]]") + 2
          val added = citekeys.map(citekey => s" [[${unwrap(lift.carried(citekey))}]]").mkString
          val joined = lines.updated(index, line.substring(0, at) + added + line.substring(at)).mkString("\n")
          carry(if crlf then joined.replace("\n", "\r\n") else joined)
        }

    private def normalised(raw: String): Option[Target] =
      val name = raw.takeWhile(_ != '|').takeWhile(_ != '#').trim.toLowerCase(Locale.ROOT)
      Option.when(name.nonEmpty && slugShaped.matches(name))(Target.lift.carried(carry(name)))

    private def heading(line: String): Boolean = line.trim.startsWith("#")
    private def level(line: String): Int = line.trim.takeWhile(_ == '#').length

    private def notUsed(lines: Vector[String]): Option[(Int, Int)] =
      lines.indexWhere(line =>
        heading(line) && line.trim.replaceAll("^#+\\s*", "").trim.toLowerCase(Locale.ROOT).startsWith("not used")
      ) match
        case -1    => None
        case start =>
          val depth = level(lines(start))
          val end = lines.indexWhere(line => heading(line) && level(line) <= depth, start + 1)
          Some((start, if end < 0 then lines.size else end))

  final case class Paragraph(first: Paragraph.Line, last: Paragraph.Line, text: Body) derives CanEqual

  object Paragraph:
    type Line = Line.T
    object Line extends Newtype[Int, Pure]:
      private[articles] def at(index: Int): Line = carry(index)
      private[articles] def index(line: Line): Int = unwrap(line)

  type Summary = Summary.T
  object Summary extends Newtype[String, Pure]

  type Tag = Tag.T
  object Tag extends Newtype[String, Pure]

  type Region = Region.T
  object Region extends Newtype[String, Pure]

  type Target = Target.T
  object Target extends Newtype[String, Pure]:
    extension (target: Target) def citekey: Option[Citekey] = Citekey.lift.parsed(target).toOption

  type Rationale = Rationale.T
  object Rationale extends Newtype[String, Pure]:
    private[articles] def stated(rationale: Rationale): Boolean = unwrap(rationale).trim.nonEmpty

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]:
    def of(clock: Clock): Time = carry(clock.instant().truncatedTo(ChronoUnit.MICROS))

  enum Kind derives CanEqual:
    case Concept, Myth, Culture, Region, Timeline, Report, Index
    case Other(word: Kind.Word)

  object Kind:
    type Word = Word.T
    object Word extends Newtype[String, Pure]:
      private[articles] def blank(word: Word): Boolean = unwrap(word).trim.isEmpty
      private[articles] def named(kind: Kind): Word = carry(kind.toString.toLowerCase(Locale.ROOT))

    def known: Vector[Kind] = Vector(Concept, Myth, Culture, Region, Timeline, Report, Index)

    def of(word: Word): Option[Kind] =
      known.find(kind => Word.named(kind) == word).orElse(Option.unless(Word.blank(word))(Other(word)))

    def word(kind: Kind): Word = kind match
      case Other(word)                                                   => word
      case Concept | Myth | Culture | Region | Timeline | Report | Index => Word.named(kind)

  final case class Filter(
      query: Option[Filter.Query],
      topics: Vector[Filter.Topic],
      tags: Vector[Tag],
      status: Vector[Filter.Status],
      places: Vector[Filter.Place],
      authors: Vector[Filter.Author],
      from: Option[Year],
      to: Option[Year],
      extraQueries: Vector[Filter.Query]
  )

  object Filter:
    type Query = Query.T
    object Query extends Newtype[String, Pure]

    type Topic = Topic.T
    object Topic extends Newtype[String, Pure]

    type Status = Status.T
    object Status extends Newtype[String, Pure]

    type Place = Place.T
    object Place extends Newtype[String, Pure]

    type Author = Author.T
    object Author extends Newtype[String, Pure]

  final case class Ref(slug: Slug, title: Title, summary: Option[Summary])

  final case class Link(from: Slug, kind: Link.Kind, target: Target)

  object Link:
    enum Kind derives CanEqual:
      case Article, Source

    def of(slug: Slug, body: Body, canonical: Map[Citekey, Citekey]): Set[Link] =
      val itself = Target.lift.carried(slug)
      body.targets
        .filterNot(_ == itself)
        .map(target =>
          target.citekey.flatMap(canonical.get) match
            case Some(citekey) => Link(slug, Kind.Source, Target.lift.carried(citekey))
            case None          => Link(slug, Kind.Article, target)
        )
        .toSet

  final case class Version(
      slug: Slug,
      body: Body,
      summary: Option[Summary],
      updated: Time,
      creator: Creator,
      replaced: Time
  ) derives CanEqual

  final case class Rewrite(
      slug: Slug,
      body: Body,
      summary: Option[Summary],
      links: Set[Link],
      expected: Time,
      at: Time
  )

  object Rewrite:
    def replaced(article: Article, rewrite: Rewrite, creator: Creator): Either[Problems, (Article, Version)] =
      if article.updated != rewrite.expected then
        Left(NonEmptyVector.one(Problem.Stale(article.slug, rewrite.expected)))
      else
        Right(
          (
            article
              .modify(_.body)
              .setTo(rewrite.body)
              .modify(_.summary)
              .setTo(rewrite.summary)
              .modify(_.updated)
              .setTo(rewrite.at),
            Version(
              slug = article.slug,
              body = article.body,
              summary = article.summary,
              updated = article.updated,
              creator = creator,
              replaced = rewrite.at
            )
          )
        )

  final case class Backlink(slug: Slug, title: Title)

  final case class Cited(target: Target, source: Option[Source])

  object Cited:
    def of(targets: Vector[Target], known: Vector[Source]): Vector[Cited] =
      val stored = known.map(source => source.citekey -> source).toMap
      targets.map(target => Cited(target, target.citekey.flatMap(stored.get)))

  final case class Identity(slug: Slug, uid: Id[Record], title: Title)

  final case class Known(articles: Vector[Identity], aliases: Map[Slug, Slug])

  final case class Entry(slug: Slug, uid: Id[Record], title: Title, period: Option[Period])

  final case class Read(slugs: Set[Slug], uids: Set[Id[Record]])

  final case class View(article: Article, backlinks: Vector[Backlink], cited: Vector[Cited])

  enum Problem extends KernelProblem derives CanEqual:
    case Missing(slug: Slug)
    case Stale(slug: Slug, expected: Time)

    def outcome: Outcome = this match
      case Missing(_)  => Outcome.NotFound
      case Stale(_, _) => Outcome.Conflict

  private[articles] trait Repository:
    def load(slug: Slug)(using ReadTx): Either[Problems, Option[Article]]
    def canonical(slug: Slug)(using ReadTx): Either[Problems, Slug]
    def slugs(using ReadTx): Either[Problems, Vector[Slug]]
    def refs(slugs: Set[Slug])(using ReadTx): Either[Problems, Vector[Ref]]
    def backlinks(target: Target, kind: Link.Kind)(using ReadTx): Either[Problems, Vector[Backlink]]
    def cites(slug: Slug)(using ReadTx): Either[Problems, Vector[Target]]
    def critiques(slug: Slug)(using ReadTx): Either[Problems, Vector[Critique.Reason]]
    def known(slugs: Set[Slug], uids: Set[Id[Record]])(using ReadTx): Either[Problems, Known]
    def unread(read: Read, page: Paging)(using ReadTx): Either[Problems, Paging.Paged[Entry]]
    def versions(slug: Slug)(using ReadTx): Either[Problems, Vector[Version]]
    def rewrite(rewrite: Rewrite, creator: Creator)(using WriteTx): Either[Problems, Unit]
