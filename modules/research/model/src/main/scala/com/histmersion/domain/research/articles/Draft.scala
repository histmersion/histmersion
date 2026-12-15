package com.histmersion
package domain.research.articles

import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.library.Citekey
import domain.library.formatting.Format
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale
import java.util.regex.Pattern

import scala.annotation.tailrec
import scala.util.matching.Regex

enum Draft derives CanEqual:
  case Edits(edits: Vector[Draft.Edit])
  case Whole(body: Article.Body)

object Draft:
  def of(edits: Vector[Edit], body: Option[Article.Body]): Either[Problems, Draft] =
    (edits.isEmpty, body.filterNot(_.blank)) match
      case (true, None)        => Left(NonEmptyVector.one(Problem.Undrafted))
      case (false, Some(_))    => Left(NonEmptyVector.one(Problem.Overdrafted))
      case (false, None)       => Right(Edits(edits))
      case (true, Some(whole)) => Right(Whole(whole))

  enum Problem extends KernelProblem derives CanEqual:
    case Undrafted, Overdrafted

    def outcome: Outcome = this match
      case Undrafted | Overdrafted => Outcome.Usage

  enum Op derives CanEqual:
    case Replace, InsertAfter, InsertBefore, Delete

  type Anchor = Anchor.T
  object Anchor extends Newtype[String, Pure]:
    private def most: Int = 48

    def head(anchor: Anchor): Anchor =
      val one = unwrap(anchor).trim.replaceAll("\\s+", " ")
      carry(if one.length <= most then one else one.take(most).trim + "…")

    private[articles] def stated(anchor: Anchor): Option[Anchor] =
      Option(unwrap(anchor).trim).filter(_.nonEmpty).map(carry)

  type Passage = Passage.T
  object Passage extends Newtype[String, Pure]:
    def none: Passage = carry("")

    private[articles] def stated(passage: Passage): Option[Passage] =
      Option.when(unwrap(passage).trim.nonEmpty)(passage)

  final case class Edit(op: Op, anchor: Anchor, text: Option[Passage]) derives CanEqual

  type Index = Index.T
  object Index extends Newtype[Int, Pure]:
    private[articles] def first: Index = carry(1)
    extension (index: Index) private[articles] def next: Index = carry(unwrap(index) + 1)

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[articles] def of(count: Int): Count = carry(count)

  type Words = Words.T
  object Words extends Newtype[Int, Pure]:
    def of(body: Article.Body): Words = carry(Prose.words(Prose.lift.carried(body)))

  enum Field derives CanEqual:
    case Anchor, Text

  enum Place derives CanEqual:
    case Anchor, Text, Formatting, Refused
    case Edited(index: Index, op: Op, head: Draft.Anchor)

  enum Flaw derives CanEqual:
    case Unanchored
    case Ambiguous(anchor: Anchor, places: Count)
    case Required(field: Field)
    case Textless
    case Escaped
    case Dangling(target: Prose)
    case SourcesCited
    case NotUsed
    case Method
    case Uncited(opening: Prose)
    case Filler(matches: Vector[Prose])
    case Formatted(issue: Format.Issue)
    case Empty

  final case class Issue(places: Vector[Place], flaw: Flaw) derives CanEqual:
    def inside(place: Place): Issue = Issue(place +: places, flaw)

  object Issue:
    def at(place: Place, flaw: Flaw): Issue = Issue(Vector(place), flaw)
    def plain(flaw: Flaw): Issue = Issue(Vector.empty, flaw)

  final case class Result(index: Index, edit: Edit, issue: Option[Issue]) derives CanEqual:
    def head: Anchor = Anchor.head(edit.anchor)
    def labelled: Option[Issue] = issue.map(_.inside(Place.Edited(index, edit.op, head)))

  final case class Applied(before: Article.Body, body: Article.Body, results: Vector[Result]) derives CanEqual

  enum Sections derives CanEqual:
    case Generated, Given

  final case class Corpus(sources: Set[Citekey], targets: Set[Slug], sections: Sections):
    private[articles] def citing(name: Prose): Boolean =
      Citekey.lift.parsed(name).toOption.exists(sources.contains) ||
        Slug.lift.parsed(name).toOption.exists(targets.contains)

  enum Fatal derives CanEqual:
    case Fatal, Recoverable

  final case class Checked(
      slug: Slug,
      kind: Article.Kind.Word,
      results: Vector[Result],
      issues: Vector[Issue],
      fatal: Fatal,
      before: Article.Body,
      after: Article.Body
  ) derives CanEqual

  def names(texts: Vector[Article.Body]): Set[Prose] =
    texts.flatMap(text => Prose.wikilinks(Prose.lift.carried(text))).toSet

  def texts(before: Article.Body, draft: Draft): Vector[Article.Body] = draft match
    case Edits(edits) => before +: edits.flatMap(_.text).map(Article.Body.lift.carried(_))
    case Whole(body)  => Vector(before, body)

  def kind(asked: Option[Article.Kind.Word], stored: Option[Article]): Article.Kind.Word =
    asked
      .flatMap(Article.Kind.Word.stated)
      .orElse(stored.map(article => Article.Kind.word(article.kind)))
      .getOrElse(Article.Kind.word(Article.Kind.Concept))

  def sections(stored: Option[Article]): Sections =
    if stored.forall(_.filter.nonEmpty) then Sections.Generated else Sections.Given

  def applied(before: Article.Body, draft: Draft, corpus: Corpus): Applied = draft match
    case Whole(body) =>
      Applied(
        before = before,
        body = Article.Body.lift.carried(Prose.trimmed(Prose.lift.carried(body))),
        results = Vector.empty
      )
    case Edits(edits) =>
      @tailrec
      def loop(rest: List[Edit], index: Index, current: Prose, done: Vector[Result]): Applied = rest match
        case Nil          => Applied(before = before, body = Article.Body.lift.carried(current), results = done)
        case edit :: tail =>
          changed(current, edit, corpus) match
            case Right(next) => loop(tail, index.next, next, done :+ Result(index, edit, None))
            case Left(issue) => loop(tail, index.next, current, done :+ Result(index, edit, Some(issue)))
      loop(edits.toList, Index.first, Prose.lift.carried(before), Vector.empty)

  private def changed(current: Prose, edit: Edit, corpus: Corpus): Either[Issue, Prose] =
    for
      anchor <- Anchor.stated(edit.anchor).toRight(Issue.plain(Flaw.Required(Field.Anchor)))
      text = edit.text.flatMap(Passage.stated)
      _ <- (edit.op, text) match
        case (Op.Delete, _)                                           => Right(())
        case (Op.Replace, None)                                       => Left(Issue.at(Place.Text, Flaw.Textless))
        case (Op.InsertAfter | Op.InsertBefore, None)                 => Left(Issue.plain(Flaw.Required(Field.Text)))
        case (Op.Replace | Op.InsertAfter | Op.InsertBefore, Some(_)) => Right(())
      _ <- edit.text
        .flatMap(passage => linked(Prose.lift.carried(passage), corpus).headOption)
        .map(issue => issue.inside(Place.Refused))
        .toLeft(())
      done <- Prose.edited(
        prose = current,
        anchor = anchor,
        op = edit.op,
        passage = edit.text.map(Prose.lift.carried(_)).getOrElse(Prose.blank)
      )
    yield done

  def linked(text: Prose, corpus: Corpus): Vector[Issue] =
    Option.when(Prose.escaped(text))(Issue.at(Place.Text, Flaw.Escaped)).toVector ++
      Prose.wikilinks(text).filterNot(corpus.citing).map(target => Issue.at(Place.Text, Flaw.Dangling(target)))

  def checked(
      slug: Slug,
      kind: Article.Kind.Word,
      applied: Applied,
      corpus: Corpus,
      formattedBefore: Vector[Format.Issue],
      formattedAfter: Vector[Format.Issue]
  ): Checked =
    val body = Prose.lift.carried(applied.body)
    val before = Prose.lift.carried(applied.before)
    val empty = Prose.blankText(body)
    val links = linked(body, corpus)
    val found =
      if empty then Vector(Issue.plain(Flaw.Empty))
      else
        val written = Prose.handWritten(body, corpus.sections)
        val uncited = Prose.uncited(body).take(3).map(paragraph => Issue.plain(Flaw.Uncited(Prose.opening(paragraph))))
        val filler = NonEmptyVector.from(Prose.filler(body)).map(found => Issue.plain(Flaw.Filler(found.toVector)))
        val known = formattedBefore.map(errorKey).toSet
        val formatted = formattedAfter
          .filter(issue => issue.severity == Format.Severity.Error)
          .distinctBy(errorKey)
          .filterNot(issue => known.contains(errorKey(issue)))
          .map(issue => Issue.at(Place.Formatting, Flaw.Formatted(issue)))
        links ++ written ++ uncited ++ filler.toVector ++ formatted
    val fatal = empty || links.toSet.diff(linked(before, corpus).toSet).nonEmpty
    Checked(
      slug = slug,
      kind = kind,
      results = applied.results,
      issues = applied.results.flatMap(_.labelled) ++ found,
      fatal = if fatal then Fatal.Fatal else Fatal.Recoverable,
      before = applied.before,
      after = applied.body
    )

  private def errorKey(issue: Format.Issue): (Format.Rule, Format.Detail, Format.Text) =
    (issue.rule, issue.detail, issue.excerpt)

  type Prose = Prose.T
  object Prose extends Newtype[String, Pure]:
    private def heading: Regex = "^#{1,6}\\s+(.+?)\\s*#*\\s*$".r
    private def wikilink: Regex = "\\[\\[([^\\]|]+)(?:\\|[^\\]]*)?\\]\\]".r
    private def citekeyLink: Regex = """\[\[((?=[a-z0-9_]*(?:_|\d{4}))[a-z][a-z0-9_]*)""".r
    private def sentenceEnd: Regex = "([^\\s]*)[.!?]+[\"”’)]*\\s+(?=(\\S))".r
    private def numbered: Regex = "^\\d+[.)] ".r
    private def leadInMost: Int = 300
    private def openingMost: Int = 200
    private def abbreviations: Set[String] =
      Set(
        "c",
        "ca",
        "cf",
        "e.g",
        "i.e",
        "etc",
        "vs",
        "al",
        "fl",
        "st",
        "mt",
        "no",
        "vol",
        "pp",
        "p",
        "ed",
        "eds",
        "dr",
        "fig"
      )
    private def fillerPhrases: Vector[String] =
      Vector(
        "it is worth noting",
        "it should be noted",
        "it is important to note",
        "interestingly",
        "notably",
        "significantly",
        "it is clear that",
        "needless to say",
        "of course",
        "as is well known",
        "it goes without saying",
        "in conclusion",
        "to summarize",
        "in summary",
        "broadly speaking",
        "generally speaking",
        "it must be emphasized",
        "it cannot be overstated",
        "plays a crucial role",
        "rich tapestry",
        "sheds light on",
        "shed new light",
        "paved the way",
        "remains to be seen",
        "further research is needed"
      )
    private def fillerPattern: Regex = fillerPhrases.map(Pattern.quote).mkString("(?i)(?:", "|", ")").r

    private[articles] def blank: Prose = carry("")

    private[articles] def trimmed(prose: Prose): Prose = carry(unwrap(prose).trim)

    private[articles] def blankText(prose: Prose): Boolean = unwrap(prose).trim.isEmpty

    private[articles] def words(prose: Prose): Int = unwrap(prose).split("\\s+").count(_.nonEmpty)

    private[articles] def escaped(prose: Prose): Boolean = unwrap(prose).contains("\\[\\[")

    private[articles] def wikilinks(prose: Prose): Vector[Prose] =
      wikilink
        .findAllMatchIn(unwrap(prose))
        .flatMap(found => Option(found.group(1)))
        .map(target => carry(target.trim))
        .toVector
        .distinct

    def opening(paragraph: Prose): Prose = carry(unwrap(paragraph).take(openingMost))

    private[articles] def filler(prose: Prose): Vector[Prose] =
      fillerPattern
        .findAllMatchIn(unwrap(prose))
        .flatMap(found => Option(found.matched))
        .map(matched => matched.toLowerCase(Locale.ROOT))
        .toVector
        .distinct
        .map(carry)

    private[articles] def uncited(prose: Prose): Vector[Prose] =
      paragraphs(prose).filter(paragraph =>
        paragraphs(paragraph).exists(inner => citekeyLink.findFirstIn(unwrap(inner)).isEmpty)
      )

    private[articles] def unlinked(prose: Prose): Vector[Prose] =
      paragraphs(prose).filter(paragraph => citekeyLink.findFirstIn(unwrap(paragraph)).isEmpty)

    private def headings(prose: Prose): Vector[String] =
      unwrap(prose).linesIterator
        .flatMap(line => heading.findFirstMatchIn(line).flatMap(found => Option(found.group(1))).map(_.trim))
        .toVector

    private def normalised(title: String): String =
      title.toLowerCase(Locale.ROOT).replaceAll("[^a-z ]", "").trim

    private[articles] def handWritten(prose: Prose, sections: Sections): Vector[Issue] =
      val titles = headings(prose)
      val cited = titles.find(title => normalised(title) == "sources cited").map(_ => Issue.plain(Flaw.SourcesCited))
      val generated = sections match
        case Sections.Generated =>
          titles.find(title => normalised(title).startsWith("not used")).map(_ => Issue.plain(Flaw.NotUsed)).toVector ++
            unwrap(prose).linesIterator.map(_.trim).find(_.startsWith("_Method")).map(_ => Issue.plain(Flaw.Method))
        case Sections.Given => Vector.empty
      cited.toVector ++ generated

    private enum Fence derives CanEqual:
      case Inside, Outside

    private enum Next derives CanEqual:
      case Listed, Unlisted

    final private case class Reading(fence: Fence, open: Vector[String], leadIn: Option[String], done: Vector[String])

    private[articles] def paragraphs(prose: Prose): Vector[Prose] =
      def flushed(reading: Reading): Reading =
        val text = reading.open.mkString.trim
        if text.isEmpty then
          Reading(fence = reading.fence, open = Vector.empty, leadIn = reading.leadIn, done = reading.done)
        else if leadIn(text) then
          Reading(fence = reading.fence, open = Vector.empty, leadIn = Some(text), done = reading.done)
        else Reading(fence = reading.fence, open = Vector.empty, leadIn = reading.leadIn, done = reading.done :+ text)
      def settled(reading: Reading, next: Next): Reading =
        val kept = next match
          case Next.Listed   => reading.done
          case Next.Unlisted => reading.done ++ reading.leadIn.toVector
        Reading(fence = reading.fence, open = reading.open, leadIn = None, done = kept)
      def blocked(reading: Reading, next: Next): Reading = settled(flushed(reading), next)
      def list(line: String): Boolean =
        line.startsWith("- ") || line.startsWith("* ") || numbered.findPrefixOf(line).isDefined
      def fenced(reading: Reading): Reading =
        val closed = blocked(reading, Next.Unlisted)
        val turned = closed.fence match
          case Fence.Inside  => Fence.Outside
          case Fence.Outside => Fence.Inside
        Reading(fence = turned, open = closed.open, leadIn = closed.leadIn, done = closed.done)
      def opened(reading: Reading, line: String): Reading =
        val started = if reading.open.isEmpty then settled(reading, Next.Unlisted) else reading
        Reading(
          fence = started.fence,
          open = started.open :+ (line + " "),
          leadIn = started.leadIn,
          done = started.done
        )
      @tailrec
      def loop(lines: List[String], reading: Reading): Reading = lines match
        case Nil          => blocked(reading, Next.Unlisted)
        case line :: rest =>
          val text = line.trim
          val next =
            if text.startsWith("```") then fenced(reading)
            else if reading.fence == Fence.Inside then reading
            else if text.isEmpty then flushed(reading)
            else if list(text) then blocked(reading, Next.Listed)
            else if text.startsWith("#") || text.startsWith("> ") || text.startsWith("|") then
              blocked(reading, Next.Unlisted)
            else if text.startsWith("_") && text.endsWith("_") then blocked(reading, Next.Unlisted)
            else opened(reading, line)
          loop(rest, next)
      val start = Reading(fence = Fence.Outside, open = Vector.empty, leadIn = None, done = Vector.empty)
      loop(unwrap(prose).linesIterator.toList, start).done.map(carry)

    private def leadIn(text: String): Boolean =
      val trimmed = text.trim
      trimmed.endsWith(":") && trimmed.length <= leadInMost && sentences(trimmed) == 1

    private def sentences(text: String): Int =
      val trimmed = text.trim
      if trimmed.isEmpty then 0
      else
        val ends = sentenceEnd.findAllMatchIn(trimmed).count { found =>
          val next = Option(found.group(2)).flatMap(_.headOption)
          val word = Option(found.group(1)).map(_.replaceAll("^[(\"“]+", "").toLowerCase(Locale.ROOT))
          next.exists(char => char.isUpper || "[“\"(".contains(char)) &&
          !word.exists(text => abbreviations.contains(text) || (text.length == 1 && text.headOption.exists(_.isLetter)))
        }
        ends + 1

    private def occurrences(text: String, needle: String): Vector[Int] =
      @tailrec
      def loop(from: Int, found: Vector[Int]): Vector[Int] =
        text.indexOf(needle, from) match
          case -1 => found
          case at => loop(at + 1, found :+ at)
      loop(0, Vector.empty)

    private def squeezed(text: String): (String, Vector[Int]) =
      @tailrec
      def loop(at: Int, kept: Vector[Char], positions: Vector[Int]): (String, Vector[Int]) =
        if at >= text.length then (kept.mkString, positions)
        else if text.charAt(at).isWhitespace then
          val end = text.indexWhere(char => !char.isWhitespace, at) match
            case -1    => text.length
            case found => found
          loop(end, kept :+ ' ', positions :+ at)
        else loop(at + 1, kept :+ text.charAt(at), positions :+ at)
      loop(0, Vector.empty, Vector.empty)

    private def located(text: String, anchor: Anchor): Either[Issue, (Int, Int)] =
      val asked = unwrap(lift.carried(anchor)).trim
      def ambiguous(count: Int): Issue =
        Issue.plain(Flaw.Ambiguous(Anchor.lift.carried(carry(asked)), Count.of(count)))
      occurrences(text = text, needle = asked) match
        case Vector(at)               => Right((at, at + asked.length))
        case exact if exact.size >= 2 => Left(ambiguous(exact.size))
        case _                        =>
          val (squeezedText, positions) = squeezed(text)
          val needle = asked.replaceAll("\\s+", " ")
          occurrences(text = squeezedText, needle = needle) match
            case Vector(at) => Right((positions(at), positions(at + needle.length - 1) + 1))
            case Vector()   => Left(Issue.at(Place.Anchor, Flaw.Unanchored))
            case several    => Left(ambiguous(several.size))

    private[articles] def edited(prose: Prose, anchor: Anchor, op: Op, passage: Prose): Either[Issue, Prose] =
      val text = unwrap(prose)
      val inserted = unwrap(passage)
      located(text, anchor).map { (start, end) =>
        op match
          case Op.Replace      => carry(text.substring(0, start) + inserted + text.substring(end))
          case Op.InsertAfter  => carry(text.substring(0, end) + inserted + text.substring(end))
          case Op.InsertBefore => carry(text.substring(0, start) + inserted + text.substring(start))
          case Op.Delete       => cut(text, (start, end))
      }

    private def cut(text: String, span: (Int, Int)): Prose =
      val before = text.substring(0, span._1)
      val after = text.substring(span._2)
      val pre = before.reverse.takeWhile(_.isWhitespace).reverse
      val post = after.takeWhile(_.isWhitespace)
      val gap = pre + post
      val head = before.dropRight(pre.length)
      val tail = after.drop(post.length)
      val joint =
        if head.isEmpty || tail.isEmpty then ""
        else if gap.count(_ == '\n') >= 2 then "\n\n"
        else if gap.contains('\n') then "\n"
        else if gap.nonEmpty then " "
        else ""
      carry(head + joint + tail + (if tail.isEmpty then post.filter(_ == '\n').take(1) else ""))
