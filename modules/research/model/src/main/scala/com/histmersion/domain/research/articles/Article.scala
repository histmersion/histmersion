package com.histmersion
package domain.research.articles

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.paging.Paging
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.kernel.time.{Period, Year}
import domain.library.Citekey
import domain.library.search.Filter as SearchFilter
import domain.library.sources.{ArticleMentions, Rename as SourceRename, Source, SourceService}
import kernel.Newtype
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.{Not, Pure}
import io.github.iltotore.iron.constraint.numeric.Negative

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
) derives CanEqual

object Article:
  final case class Note(article: Article, generated: Option[Body]):
    def body: Option[Body] = Body.note(article.body, generated)

  object Note:
    type Text = Text.T
    object Text extends Newtype[String, Pure]

    trait Format:
      def written(note: Note): Text
      def read(text: Text, slug: Slug.Asked, kind: Kind.Word): Either[Problems, Option[Read]]

    final case class Read(slug: Slug.Asked, put: Put.Asked)

    type Mtime = Mtime.T
    object Mtime extends Newtype[Long, Pure]:
      extension (mtime: Mtime)
        def compared(time: Time): Freshness =
          if unwrap(mtime) < Time.millis(time) then Freshness.Stale else Freshness.Fresh

    enum Freshness derives CanEqual:
      case Fresh, Stale

  type Title = Title.T
  object Title extends Newtype[String, Pure]:
    def stated(title: Title): Either[Problems, Title] =
      kept(title).toRight(NonEmptyVector.one(Problem.Untitled))

    def kept(title: Title): Option[Title] = Option(unwrap(title).trim).filter(_.nonEmpty).map(carry)

    def listed: Ordering[Title] =
      Ordering.fromLessThan((one, other) => before(one = unwrap(one), other = unwrap(other)))

    private[articles] def tokens(title: Title): Vector[Listing.Token] = Listing.Token.split(unwrap(title))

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
    private def generatedStart: String = "<!-- generated from the article's filter: edits here are not kept -->"
    private def generatedEnd: String = "<!-- end of generated sections -->"
    private def ledeHeadings: Set[String] = Set("## summary", "## lede", "## abstract")
    private def emphasis: Vector[String] = Vector("**", "__", "*", "_")

    def joined(parts: Vector[Body]): Body = carry(parts.map(unwrap).mkString)

    def note(written: Body, generated: Option[Body]): Option[Body] =
      val parts = (Vector(written) ++ generated).map(unwrap).map(_.trim).filter(_.nonEmpty)
      Option.when(parts.nonEmpty)(carry(parts.mkString("\n\n")))

    private[articles] def tokens(body: Body): Vector[Listing.Token] = Listing.Token.split(unwrap(body))

    extension (body: Body)
      def appended(text: Body, section: Option[Patch.Section]): Either[Problems, Body] =
        val added = unwrap(text).trim
        val written = unwrap(body)
        section match
          case None =>
            Right(carry(if written.trim.isEmpty then added else s"${written.stripTrailing}\n\n$added"))
          case Some(named) =>
            val wanted = Patch.Section.heading(named)
            val lines = written.split("\n", -1).toVector
            lines.indexWhere(line => heading(line) && headingText(line) == wanted) match
              case -1    => Left(NonEmptyVector.one(Problem.Sectionless(named)))
              case found =>
                val depth = level(lines(found))
                val next = lines.indexWhere(line => heading(line) && level(line) <= depth, found + 1)
                val at = if next < 0 then lines.size else next
                val after = lines.drop(at)
                val tail = if after.isEmpty then "" else "\n\n" + after.mkString("\n")
                Right(carry(lines.take(at).mkString("\n").stripTrailing + "\n\n" + added + tail))

      private[articles] def blank: Boolean = unwrap(body).trim.isEmpty

      def title: Option[Title] =
        unwrap(body).linesIterator
          .map(_.trim)
          .find(_.nonEmpty)
          .filter(_.startsWith("# "))
          .map(line => Title.lift.carried(carry(line.drop(2).trim)))
          .flatMap(Title.kept)

      def wordCount: Version.WordCount =
        val text = unwrap(body).dropWhile(_ == ' ').reverse.dropWhile(_ == ' ').reverse
        Version.WordCount.counted(text.split("(?U)\\s+", -1).length)

      def withoutGenerated: Body =
        val text = unwrap(body)
        text.indexOf(generatedStart) match
          case -1    => body
          case start =>
            val end = text.indexOf(generatedEnd, start)
            val tail = if end < 0 then "" else text.substring(end + generatedEnd.length)
            val kept = if tail.trim.isEmpty then "" else "\n\n" + tail.dropWhile(_.isWhitespace)
            carry((text.substring(0, start).stripTrailing + kept).trim)

      def lede: Option[Summary] =
        val lines = unwrap(body).linesIterator.toVector.dropWhile(_.trim.isEmpty)
        val titled = lines.headOption.exists(_.trim.startsWith("# "))
        val opened = (if titled then lines.drop(1) else lines).dropWhile(_.trim.isEmpty)
        val headed = opened.headOption.exists(line => ledeHeadings.contains(line.trim.toLowerCase(Locale.ROOT)))
        val paragraph = (if headed then opened.drop(1) else opened).dropWhile(_.trim.isEmpty).takeWhile(_.trim.nonEmpty)
        val text = paragraph.map(_.trim).mkString(" ").trim
        val plain = emphasis
          .foldLeft(text)((kept, mark) =>
            if kept.length > 2 * mark.length && kept.startsWith(mark) && kept.endsWith(mark) then
              kept.drop(mark.length).dropRight(mark.length)
            else kept
          )
          .trim
        Option
          .when(plain.nonEmpty && !plain.startsWith("#") && !plain.startsWith("!"))(carry(plain))
          .map(Summary.lift.carried(_))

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

      def retargeted(from: Target, to: Target): Option[Body] =
        retargeted(Map(from -> to))

      def retargeted(targets: Map[Target, Target]): Option[Body] =
        val text = unwrap(body)
        def moving(found: Regex.Match): Option[(String, Target)] =
          Option(found.group(2))
            .filter(_ => !Option(found.group(1)).exists(_.nonEmpty))
            .flatMap(raw => normalised(raw).flatMap(targets.get).map(raw -> _))
        Option.when(link.findAllMatchIn(text).exists(moving(_).nonEmpty))(
          carry(
            link.replaceSomeIn(
              text,
              found =>
                moving(found).map { (raw, target) =>
                  val next = unwrap(lift.carried(target))
                  val matched = text.substring(found.start, found.end)
                  val name = raw.takeWhile(char => char != '|' && char != '#')
                  val lead = name.takeWhile(_.isWhitespace)
                  val trail = name.reverse.takeWhile(_.isWhitespace).reverse
                  val rewritten = lead + next + trail + raw.drop(name.length)
                  val (start, end) = (found.start(2) - found.start, found.end(2) - found.start)
                  Regex.quoteReplacement(matched.take(start) + rewritten + matched.drop(end))
                }
            )
          )
        )

    private[articles] def mentioning(texts: Vector[Body], name: Target): Boolean =
      val needle = unwrap(lift.carried(name)).toLowerCase(Locale.ROOT)
      texts.exists(text => unwrap(text).toLowerCase(Locale.ROOT).contains(needle))

    private def normalised(raw: String): Option[Target] =
      val name = raw.takeWhile(_ != '|').takeWhile(_ != '#').trim.toLowerCase(Locale.ROOT)
      Option.when(name.nonEmpty && slugShaped.matches(name))(Target.lift.carried(carry(name)))

    private def heading(line: String): Boolean = line.trim.startsWith("#")
    private def level(line: String): Int = line.trim.takeWhile(_ == '#').length
    private[articles] def headingText(line: String): String =
      line.trim.replaceAll("^#+\\s*", "").trim.toLowerCase(Locale.ROOT)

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
  object Summary extends Newtype[String, Pure]:
    private def standIns: Set[String] =
      Set("placeholder", "todo", "tbd", "tba", "fixme", "xxx", "summary", "tk", "na", "n a", "none", "wip")

    def stated(summary: Summary): Either[Problems, Option[Summary]] =
      val text = unwrap(summary).trim
      val words = text.toLowerCase(Locale.ROOT).replaceAll("[^a-z]+", " ").trim
      if text.isEmpty then Right(None)
      else if standIns.contains(words) || words.startsWith("lorem ipsum") then
        Left(NonEmptyVector.one(Problem.StandIn(summary)))
      else Right(Some(carry(text)))

    private[articles] def tokens(summary: Summary): Vector[Listing.Token] = Listing.Token.split(unwrap(summary))

    type Chars = Chars.T
    object Chars extends Newtype[Int, Pure]:
      private[articles] def counted(chars: Int): Chars = carry(chars)
      extension (chars: Chars) private[articles] def exceeds(length: Int): Boolean = unwrap(chars) > length

    enum Lack derives CanEqual:
      case Missing
      case StandIn(summary: Summary)
      case Short(chars: Chars, summary: Summary)

    def lacking(summary: Option[Summary], least: Chars): Option[Lack] =
      val text = summary.fold("")(unwrap(_).trim)
      val trimmed = carry(text)
      if text.isEmpty then Some(Lack.Missing)
      else if stated(trimmed).isLeft then Some(Lack.StandIn(trimmed))
      else Option.when(least.exceeds(text.length))(Lack.Short(Chars.counted(text.length), trimmed))

    private def previewCodePoints: Int = 200

    extension (summary: Summary)
      def preview: Summary =
        val text = unwrap(summary)
        val kept = previewCodePoints.min(text.codePointCount(0, text.length))
        carry(text.substring(0, text.offsetByCodePoints(0, kept)))

  type Tag = Tag.T
  object Tag extends Newtype[String, Pure]:
    def kept(tags: Vector[Tag]): Vector[Tag] =
      tags.map(tag => carry(unwrap(tag).trim)).filter(unwrap(_).nonEmpty).distinct
    private[articles] def listed(tags: Vector[Tag]): Vector[Tag] = pieces(tags.map(unwrap)).map(carry)

    def changed(current: Vector[Tag], change: Patch.Tags): Vector[Tag] =
      val removed = change.remove.toSet
      (change.replace.getOrElse(current).filterNot(removed) ++ change.add.filterNot(removed)).distinct

  type Region = Region.T
  object Region extends Newtype[String, Pure]:
    def kept(regions: Vector[Region]): Vector[Region] =
      regions.map(region => carry(unwrap(region).trim)).filter(unwrap(_).nonEmpty).distinct

  type Target = Target.T
  object Target extends Newtype[String, Pure]:
    extension (target: Target) def citekey: Option[Citekey] = Citekey.lift.parsed(target).toOption

  type Rationale = Rationale.T
  object Rationale extends Newtype[String, Pure]:
    private[articles] def stated(rationale: Rationale): Boolean = unwrap(rationale).trim.nonEmpty

    private[articles] def collapsed(rationale: Rationale): Rationale =
      carry(unwrap(rationale).trim.replaceAll("\\s+", " "))

    private[articles] def length(rationale: Rationale): Chars = Chars.counted(unwrap(rationale).length)

    type Chars = Chars.T
    object Chars extends Newtype[Int, Pure]:
      private[articles] def counted(length: Int): Chars = carry(length)
      extension (chars: Chars) private[articles] def exceeds(most: Chars): Boolean = unwrap(chars) > unwrap(most)

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]:
    private[articles] def millis(time: Time): Long = unwrap(time).toEpochMilli

    def of(clock: Clock): Time = carry(clock.instant().truncatedTo(ChronoUnit.MICROS))

    def following(previous: Time, clock: Clock): Time =
      val now = unwrap(of(clock))
      val earliest = unwrap(previous).plus(1L, ChronoUnit.MICROS)
      carry(if now.isBefore(earliest) then earliest else now)

  enum Kind derives CanEqual:
    case Concept, Myth, Culture, Region, Timeline, Report, Index
    case Other(word: Kind.Word)

  object Kind:
    type Word = Word.T
    object Word extends Newtype[String, Pure]:
      private[articles] def blank(word: Word): Boolean = unwrap(word).trim.isEmpty
      private[articles] def named(kind: Kind): Word = carry(kind.toString.toLowerCase(Locale.ROOT))
      private[articles] def written(word: Word): Option[Word] =
        Option(unwrap(word).trim.toLowerCase(Locale.ROOT)).filter(shaped.matches).map(carry)
      private[articles] def stated(word: Word): Option[Word] = Option(unwrap(word).trim).filter(_.nonEmpty).map(carry)
      private[articles] def asked(word: Word): Option[Word] =
        Option(unwrap(word).trim.toLowerCase(Locale.ROOT)).filter(_.nonEmpty).map(carry)
      private def shaped: Regex = "[a-z][a-z0-9_-]*".r

    def known: Vector[Kind] = Vector(Concept, Myth, Culture, Region, Timeline, Report, Index)

    def written(word: Word): Either[Problems, Kind] =
      Word.written(word).flatMap(of).toRight(NonEmptyVector.one(Problem.Unkind(word)))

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
    object Query extends Newtype[String, Pure]:
      private[articles] def trimmed(queries: Vector[Query]): Vector[Query] =
        queries.map(query => carry(unwrap(query).trim)).filter(unwrap(_).nonEmpty).distinct

    type Topic = Topic.T
    object Topic extends Newtype[String, Pure]:
      private[articles] def cleaned(topics: Vector[Topic]): Vector[Topic] = pieces(topics.map(unwrap)).map(carry)

    type Status = Status.T
    object Status extends Newtype[String, Pure]:
      private[articles] def cleaned(statuses: Vector[Status]): Vector[Status] =
        pieces(statuses.map(unwrap)).map(word => carry(word.toLowerCase(Locale.ROOT))).distinct
      private[articles] def known(status: Status): Boolean =
        SearchFilter.StatusWord.status(SearchFilter.StatusWord.lift.carried(status)).nonEmpty

    type Place = Place.T
    object Place extends Newtype[String, Pure]:
      private[articles] def cleaned(places: Vector[Place]): Vector[Place] = pieces(places.map(unwrap)).map(carry)

    type Author = Author.T
    object Author extends Newtype[String, Pure]:
      private[articles] def cleaned(authors: Vector[Author]): Vector[Author] = pieces(authors.map(unwrap)).map(carry)

    def normalised(filter: Filter): Either[Problems, Option[Filter]] =
      val status = Status.cleaned(filter.status)
      val tidy = Filter(
        query = Query.trimmed(filter.query.toVector).headOption,
        topics = Topic.cleaned(filter.topics),
        tags = Tag.listed(filter.tags),
        status = status,
        places = Place.cleaned(filter.places),
        authors = Author.cleaned(filter.authors),
        from = filter.from,
        to = filter.to,
        extraQueries = Query.trimmed(filter.extraQueries)
      )
      val anchored = tidy.query.nonEmpty || tidy.topics.nonEmpty || tidy.tags.nonEmpty || tidy.status.nonEmpty ||
        tidy.places.nonEmpty || tidy.authors.nonEmpty || tidy.from.nonEmpty || tidy.to.nonEmpty
      val inverted =
        tidy.from.zip(tidy.to).collect { case (from, to) if from.follows(to) => Problem.Inverted(from = from, to = to) }
      NonEmptyVector.from(status.filterNot(Status.known)).map(Problem.UnknownStatus(_)).orElse(inverted) match
        case Some(problem)                                   => Left(NonEmptyVector.one(problem))
        case None if !anchored && tidy.extraQueries.nonEmpty => Left(NonEmptyVector.one(Problem.Unanchored))
        case None                                            => Right(Option.when(anchored)(tidy))

  private def pieces(values: Vector[String]): Vector[String] =
    values.flatMap(_.split(",")).map(_.trim).filter(_.nonEmpty).distinct

  final case class Ref(slug: Slug, title: Title, summary: Option[Summary])

  type Rows = Rows.T
  object Rows extends Newtype[Int, Pure]:
    private[articles] def of(rows: Int): Rows = carry(rows)

  final case class Reasoned(slug: Slug, reasons: Map[Target, Rationale], expected: Time, at: Time)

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

  object Version:
    type Id = Id.T
    object Id extends Newtype[Long, Pure]:
      def after(last: Option[Id]): Id = carry(last.fold(1L)(issued => unwrap(issued) + 1L))

    type Most = Most.T
    object Most extends Newtype[Int, Not[Negative]]:
      extension (most: Most) def first[A](all: Vector[A]): Vector[A] = all.take(unwrap(most))

    type WordCount = WordCount.T
    object WordCount extends Newtype[Int, Pure]:
      private[articles] def counted(words: Int): WordCount = carry(words)

    final case class Saved(id: Id, version: Version) derives CanEqual

    object Saved:
      def newestFirst: Ordering[Saved] =
        Ordering.by[Saved, (Time, Id)](saved => (saved.version.replaced, saved.id)).reverse

  final case class Rewrite(
      slug: Slug,
      body: Body,
      summary: Option[Summary],
      links: Set[Link],
      expected: Time,
      at: Time
  )

  object Rewrite:
    def relinked(
        sources: SourceService,
        article: Article,
        body: Body,
        summary: Option[Summary],
        at: Time
    ): Either[Problems, Rewrite] =
      val cited = body.targets.flatMap(_.citekey).toSet
      val known =
        if cited.isEmpty then Right(Map.empty[Citekey, Citekey])
        else
          sources
            .known(cited, Set.empty)
            .map(found => found.renamed ++ found.sources.map(source => source.citekey -> source.citekey))
      known.map(canonical =>
        Rewrite(
          slug = article.slug,
          body = body,
          summary = summary,
          links = Link.of(article.slug, body, canonical),
          expected = article.updated,
          at = at
        )
      )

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

  final case class Rename private (from: Slug, to: Slug):
    def after(slug: Slug): Slug = if slug == from then to else slug

    def retexted(article: Article): Option[Rename.Text] =
      val (moved, next) = (Target.lift.carried(from), Target.lift.carried(to))
      val body = article.body.retargeted(from = moved, to = next)
      val summary = article.summary.map(text =>
        Body.lift.carried(text).retargeted(from = moved, to = next).fold(text)(Summary.lift.carried(_))
      )
      val rekeyed = article.reasons.contains(moved)
      Option.when(body.nonEmpty || summary != article.summary || rekeyed)(
        Rename.Text(
          body = body.getOrElse(article.body),
          summary = summary,
          reasons = article.reasons.map((target, text) => (if target == moved then next else target) -> text)
        )
      )

  object Rename:
    def of(from: Slug, to: Slug): Either[Problems, Rename] =
      Either.cond(from != to, new Rename(from = from, to = to), NonEmptyVector.one(Problem.Taken(to)))

    trait Follower:
      def followed(from: Slug, to: Slug)(using WriteTx): Either[Problems, Unit]

    object Follower:
      def none: Follower = Unfollowed

      private object Unfollowed extends Follower:
        def followed(from: Slug, to: Slug)(using WriteTx): Either[Problems, Unit] = Right(())

    private[articles] def mentions(slug: Slug, article: Article): Boolean =
      val texts = article.body +: (article.summary.map(Body.lift.carried(_)).toVector ++
        article.reasons.toVector.flatMap((target, text) => Vector(Body.lift.carried(target), Body.lift.carried(text))))
      Body.mentioning(texts, Target.lift.carried(slug))

    final case class Text(body: Body, summary: Option[Summary], reasons: Map[Target, Rationale])

    final case class Retext(
        slug: Slug,
        text: Text,
        links: Set[Link],
        expected: Time,
        at: Time
    )

    object Retext:
      def applied(article: Article, retext: Retext, creator: Creator): Either[Problems, (Article, Version)] =
        Either.cond(
          article.updated == retext.expected,
          (
            article
              .modify(_.body)
              .setTo(retext.text.body)
              .modify(_.summary)
              .setTo(retext.text.summary)
              .modify(_.reasons)
              .setTo(retext.text.reasons)
              .modify(_.updated)
              .setTo(retext.at),
            Version(
              slug = article.slug,
              body = article.body,
              summary = article.summary,
              updated = article.updated,
              creator = creator,
              replaced = retext.at
            )
          ),
          NonEmptyVector.one(Problem.Stale(article.slug, retext.expected))
        )

    final case class Planned(rename: Rename, mentioning: Set[Slug], retexts: Vector[Retext], expected: Time)

    final case class Done(from: Slug, to: Slug, rewritten: Vector[Slug])

  final case class Put private (
      title: Title,
      kind: Kind,
      body: Body,
      summary: Option[Summary],
      tags: Vector[Tag],
      regions: Vector[Region],
      period: Option[Period],
      filter: Option[Filter],
      reasons: Map[Citekey, Rationale]
  ):
    def named: Set[Citekey] = reasons.keySet ++ body.targets.flatMap(_.citekey)

    def written(slug: Slug, canonical: Map[Citekey, Citekey], made: Made): Written =
      Written(
        article = Article(
          slug = slug,
          uid = made.uid,
          title = title,
          kind = kind,
          body = body,
          summary = summary,
          tags = tags,
          regions = regions,
          period = period,
          filter = filter,
          reasons = reasons.map((citekey, text) => Target.lift.carried(canonical.getOrElse(citekey, citekey)) -> text),
          creator = made.creator,
          origin = made.origin,
          created = Some(made.at),
          updated = made.at
        ),
        links = Link.of(slug, body, canonical)
      )

  object Put:
    final case class Asked(
        title: Title,
        kind: Kind.Word,
        body: Body,
        summary: Option[Summary],
        tags: Vector[Tag],
        regions: Vector[Region],
        start: Option[Year],
        end: Option[Year],
        filter: Option[Filter],
        reasons: Vector[Reason]
    )

    final case class Reason(name: Reason.Name, text: Rationale)

    object Reason:
      type Name = Name.T
      object Name extends Newtype[String, Pure]:
        private[articles] def citekey(name: Name): Either[Problems, Citekey] =
          val cleaned = carry(unwrap(name).trim.stripPrefix("[[").stripSuffix("]]").trim.toLowerCase(Locale.ROOT))
          Citekey.lift.parsed(cleaned).left.map(_ => NonEmptyVector.one(Problem.Unnamed(name)))

      final case class Stated(citekey: Citekey, text: Option[Rationale])

      def stated(reasons: Vector[Reason], most: Rationale.Chars): Either[Problems, Vector[Stated]] =
        @tailrec
        def loop(rest: List[Reason], kept: Vector[Stated]): Either[Problems, Vector[Stated]] = rest match
          case Nil            => Right(kept)
          case reason :: tail =>
            val text = Rationale.collapsed(reason.text)
            val length = Rationale.length(text)
            Name.citekey(reason.name) match
              case Left(problems)                         => Left(problems)
              case Right(citekey) if length.exceeds(most) =>
                Left(NonEmptyVector.one(Problem.Overlong(citekey, length = length, most = most)))
              case Right(citekey) => loop(tail, kept :+ Stated(citekey, Option.when(Rationale.stated(text))(text)))
        loop(reasons.toList, Vector.empty)

      def applied[K](current: Map[K, Rationale], stated: Vector[Stated], key: Citekey -> K): Map[K, Rationale] =
        @tailrec
        def loop(rest: List[Stated], kept: Map[K, Rationale]): Map[K, Rationale] = rest match
          case Nil                                 => kept
          case Stated(citekey, Some(text)) :: tail => loop(tail, kept.updated(key(citekey), text))
          case Stated(citekey, None) :: tail       => loop(tail, kept - key(citekey))
        loop(stated.toList, current)

    def of(asked: Asked, most: Rationale.Chars): Either[Problems, Put] =
      for
        title <- Title.stated(asked.title)
        kind <- Kind.written(asked.kind)
        period <- spanned(start = asked.start, end = asked.end)
        stated <- asked.summary.fold[Either[Problems, Option[Summary]]](Right(None))(Summary.stated)
        filter <- asked.filter.fold[Either[Problems, Option[Filter]]](Right(None))(Filter.normalised)
        reasons <- explained(asked.reasons, most)
      yield new Put(
        title = title,
        kind = kind,
        body = asked.body.withoutGenerated,
        summary = stated.orElse(asked.body.lede),
        tags = Tag.kept(asked.tags),
        regions = Region.kept(asked.regions),
        period = period,
        filter = filter,
        reasons = reasons
      )

    private def spanned(start: Option[Year], end: Option[Year]): Either[Problems, Option[Period]] = (start, end) match
      case (Some(first), Some(last)) => Period.from(start = first, end = last).map(Some(_))
      case (None, None)              => Right(None)
      case _                         => Left(NonEmptyVector.one(Problem.HalfPeriod))

    private def explained(reasons: Vector[Reason], most: Rationale.Chars): Either[Problems, Map[Citekey, Rationale]] =
      Reason.stated(reasons, most).map(stated => Reason.applied(Map.empty, stated, identity))

  final case class Made(uid: Id[Record], origin: Id[Origin], creator: Creator, at: Time)

  final case class Written(article: Article, links: Set[Link]):
    def over(stored: Option[Article], creator: Creator): (Article, Option[Version]) = stored match
      case None           => (article, None)
      case Some(replaced) =>
        (
          article
            .modify(_.uid)
            .setTo(replaced.uid)
            .modify(_.origin)
            .setTo(replaced.origin)
            .modify(_.creator)
            .setTo(replaced.creator)
            .modify(_.created)
            .setTo(replaced.created),
          Some(
            Version(
              slug = replaced.slug,
              body = replaced.body,
              summary = replaced.summary,
              updated = replaced.updated,
              creator = creator,
              replaced = article.updated
            )
          )
        )

  final case class Patch private (
      title: Option[Title],
      kind: Option[Kind],
      body: Option[Body],
      append: Option[Patch.Append],
      summary: Option[Summary],
      tags: Option[Patch.Tags],
      regions: Option[Vector[Region]],
      period: Option[Period],
      filter: Option[Option[Filter]],
      reasons: Vector[Put.Reason.Stated],
      critiques: Vector[Critique.Named],
      reach: Patch.Reach
  ):
    def bodyOver(current: Article): Either[Problems, Body] =
      val base = body.map(_.withoutGenerated).getOrElse(current.body)
      append.fold[Either[Problems, Body]](Right(base))(added => base.appended(added.text, added.section))

    def named(written: Body): Set[Citekey] =
      reasons.map(_.citekey).toSet ++ written.targets.flatMap(_.citekey) ++
        critiques.flatMap(named => Vector(named.src, named.dst))

    def over(current: Article, written: Body, canonical: Map[Citekey, Citekey]): Article =
      current
        .modify(_.title)
        .setTo(title.getOrElse(current.title))
        .modify(_.kind)
        .setTo(kind.getOrElse(current.kind))
        .modify(_.body)
        .setTo(written)
        .modify(_.summary)
        .setTo(summary.orElse(current.summary))
        .modify(_.tags)
        .setTo(tags.fold(current.tags)(Tag.changed(current.tags, _)))
        .modify(_.regions)
        .setTo(Region.kept(regions.getOrElse(current.regions)))
        .modify(_.period)
        .setTo(period.orElse(current.period))
        .modify(_.filter)
        .setTo(filter.getOrElse(current.filter))
        .modify(_.reasons)
        .setTo(
          Put.Reason.applied(
            current.reasons,
            reasons,
            citekey => Target.lift.carried(canonical.getOrElse(citekey, citekey))
          )
        )

  object Patch:
    type Section = Section.T
    object Section extends Newtype[String, Pure]:
      private[articles] def stated(section: Section): Option[Section] =
        Option(unwrap(section).trim).filter(_.nonEmpty).map(carry)
      private[articles] def heading(section: Section): String = Body.headingText(unwrap(section))

    final case class Append(text: Body, section: Option[Section])

    final case class Tags(add: Vector[Tag], remove: Vector[Tag], replace: Option[Vector[Tag]])

    final case class Span(start: Year, end: Year)

    enum Reach derives CanEqual:
      case Article, Critiques

    final case class Asked(
        title: Option[Title],
        summary: Option[Summary],
        body: Option[Body],
        append: Option[Body],
        section: Option[Section],
        tags: Option[Tags],
        regions: Option[Vector[Region]],
        period: Option[Span],
        kind: Option[Kind.Word],
        expected: Option[Time],
        filter: Option[Filter],
        reasons: Vector[Put.Reason],
        critiques: Vector[Critique.Asked]
    ):
      def reach: Reach =
        val untouched = title.isEmpty && summary.isEmpty && body.isEmpty && append.isEmpty && section.isEmpty &&
          tags.isEmpty && regions.isEmpty && period.isEmpty && kind.isEmpty && filter.isEmpty && reasons.isEmpty
        if critiques.nonEmpty && untouched then Reach.Critiques else Reach.Article

    def of(asked: Asked, most: Rationale.Chars): Either[Problems, Patch] =
      for
        kind <- optional(asked.kind)(Kind.written)
        period <- optional(asked.period)(span => Period.from(start = span.start, end = span.end))
        summary <- asked.summary.fold[Either[Problems, Option[Summary]]](Right(None))(Summary.stated)
        filter <- optional(asked.filter)(Filter.normalised)
        reasons <- Put.Reason.stated(asked.reasons, most)
        critiques <- Critique.named(asked.critiques, most)
      yield new Patch(
        title = asked.title.flatMap(Title.kept),
        kind = kind,
        body = asked.body,
        append = asked.append
          .map(_.withoutGenerated)
          .filterNot(_.blank)
          .map(text => Append(text, asked.section.flatMap(Section.stated))),
        summary = summary,
        tags = asked.tags,
        regions = asked.regions,
        period = period,
        filter = filter,
        reasons = reasons,
        critiques = critiques,
        reach = asked.reach
      )

    private def optional[A, B](asked: Option[A])(parsed: A => Either[Problems, B]): Either[Problems, Option[B]] =
      asked.fold[Either[Problems, Option[B]]](Right(None))(value => parsed(value).map(Some(_)))

    def precondition(current: Article, expected: Option[Time]): Either[Problems, Time] =
      expected.fold[Either[Problems, Time]](Right(current.updated))(asked =>
        Either.cond(asked == current.updated, asked, NonEmptyVector.one(Problem.Stale(current.slug, asked)))
      )

  final case class Patched(
      slug: Slug,
      expected: Time,
      written: Option[Written],
      changes: Vector[Critique.Change],
      at: Time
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

  final case class View(
      article: Article,
      backlinks: Vector[Backlink],
      noted: Vector[ArticleMentions.Noting],
      cited: Vector[Cited]
  )

  enum Problem extends KernelProblem derives CanEqual:
    case Missing(slug: Slug)
    case Stale(slug: Slug, expected: Time)
    case Untitled
    case Unkind(word: Kind.Word)
    case HalfPeriod
    case InvalidNoteYear
    case StandIn(summary: Summary)
    case Unnamed(name: Put.Reason.Name)
    case Overlong(citekey: Citekey, length: Rationale.Chars, most: Rationale.Chars)
    case UnknownStatus(statuses: NonEmptyVector[Filter.Status])
    case Inverted(from: Year, to: Year)
    case Unanchored
    case Sectionless(section: Patch.Section)
    case Unsourced(name: Critique.Name)
    case OverlongCritique(src: Critique.Name, dst: Critique.Name, length: Rationale.Chars, most: Rationale.Chars)
    case Undisputed(one: Citekey, other: Citekey)
    case Unversioned(slug: Slug, id: Version.Id)
    case Taken(slug: Slug)
    case Aliased(slug: Slug, other: Slug)

    def outcome: Outcome = this match
      case Missing(_) | Sectionless(_) | Unversioned(_, _)                               => Outcome.NotFound
      case Stale(_, _) | Taken(_) | Aliased(_, _)                                        => Outcome.Conflict
      case Untitled | Unkind(_) | HalfPeriod | InvalidNoteYear | StandIn(_) | Unnamed(_) => Outcome.Usage
      case Overlong(_, _, _) | UnknownStatus(_) | Inverted(_, _) | Unanchored            => Outcome.Usage
      case Unsourced(_) | OverlongCritique(_, _, _, _) | Undisputed(_, _)                => Outcome.Usage

  private[articles] trait Repository:
    def inventory(using ReadTx): Either[Problems, ResearchInventory]
    def load(slug: Slug)(using ReadTx): Either[Problems, Option[Article]]
    def canonical(slug: Slug)(using ReadTx): Either[Problems, Slug]
    def slugs(using ReadTx): Either[Problems, Vector[Slug]]
    def every(using ReadTx): Either[Problems, Vector[Article]]
    def refs(slugs: Set[Slug])(using ReadTx): Either[Problems, Vector[Ref]]
    def backlinks(target: Target, kind: Link.Kind)(using ReadTx): Either[Problems, Vector[Backlink]]
    def cites(slug: Slug)(using ReadTx): Either[Problems, Vector[Target]]
    def cited(using ReadTx): Either[Problems, Vector[Citekey]]
    def listed(query: Listing.Query)(using ReadTx): Either[Problems, Listing]
    def critiques(slug: Slug)(using ReadTx): Either[Problems, Vector[Critique.Reason]]
    def known(slugs: Set[Slug], uids: Set[Id[Record]])(using ReadTx): Either[Problems, Known]
    def unread(read: Read, page: Paging)(using ReadTx): Either[Problems, Paging.Paged[Entry]]
    def versions(slug: Slug, most: Version.Most)(using ReadTx): Either[Problems, Vector[Version.Saved]]
    def version(slug: Slug, id: Version.Id)(using ReadTx): Either[Problems, Option[Version.Saved]]
    def rewrite(rewrite: Rewrite, creator: Creator)(using WriteTx): Either[Problems, Unit]
    def put(written: Written, creator: Creator)(using WriteTx): Either[Problems, Unit]
    def patch(patched: Patched, creator: Creator)(using WriteTx): Either[Problems, Unit]
    def mentioning(slug: Slug)(using ReadTx): Either[Problems, Vector[Article]]
    def rename(planned: Rename.Planned, creator: Creator)(using WriteTx): Either[Problems, Unit]
    def delete(slug: Slug)(using WriteTx): Either[Problems, Article]
    def repointed(from: Citekey, to: Citekey)(using WriteTx): Either[Problems, Rows]
    def naming(needles: Vector[SourceRename.Needle])(using ReadTx): Either[Problems, Vector[Article]]
    def links(slugs: Set[Slug])(using ReadTx): Either[Problems, Vector[Link]]
    def retext(retexts: Vector[Rename.Retext], creator: Creator)(using WriteTx): Either[Problems, Unit]
    def reasoned(changes: Vector[Reasoned])(using WriteTx): Either[Problems, Unit]
