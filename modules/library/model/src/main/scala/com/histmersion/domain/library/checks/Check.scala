package com.histmersion
package domain.library.checks

import domain.kernel.creator.Creator
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.citations.Edge
import domain.library.findings.Finding
import domain.library.formatting.Format
import domain.library.sources.{Body, Source}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale
import java.util.regex.Pattern

import scala.annotation.tailrec

final case class Check(rule: Check.Rule, items: Vector[Check.Item])

object Check:
  enum Rule derives CanEqual:
    case DanglingEdges, UnresolvedShortCitekeys, NoFindings, NoPeriod, NoRegions, EmptySummary, UnassessedStatus,
      DuplicateDoi, DuplicateSha256, OrphanSources, StaleChunks, UndatedFindings, UnlocatedFindings, LegacyFigureLinks,
      NonCanonicalTag, MissingYear, YearCitekeyMismatch, AuthorPipe, SupersededWithoutEdge, NoteMarkdown

  object Rule:
    def all: Vector[Rule] = values.toVector

  final case class Item(citekey: Citekey, detail: Detail)

  enum Detail derives CanEqual:
    case Titled(title: Source.Title)
    case Dangling(kind: Edge.Kind, target: Edge.Name, form: Form, closest: Vector[Citekey])
    case Resolves(kind: Edge.Kind, target: Edge.Name, to: Citekey)
    case Ambiguous(kind: Edge.Kind, target: Edge.Name, between: Vector[Citekey], more: Count)
    case Duplicate(field: Field, key: Text, others: Vector[Citekey])
    case Unindexed(chars: Count)
    case Claimed(id: Finding.Id, claim: Finding.Claim)
    case Figures(links: Count)
    case Tagged(tag: Source.Tag, canonical: Text)
    case Mismatch(written: Text, stored: Year)
    case Piped(author: Source.Author)
    case Formatted(issue: Format.Issue)

  enum Field derives CanEqual:
    case Doi, Sha256

  enum Form derives CanEqual:
    case CitekeyShaped, Concept

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[checks] def of(count: Int): Count = carry(count)

    extension (count: Count) private[checks] def size: Int = unwrap(count)

  type Suggestions = Suggestions.T
  object Suggestions extends Newtype[Int, Pure]:
    extension (suggestions: Suggestions) private[checks] def most: Int = unwrap(suggestions).max(0)

  type Budget = Budget.T
  object Budget extends Newtype[Long, Pure]:
    extension (budget: Budget) private[checks] def chars: Long = unwrap(budget)

    def selected[A](budget: Budget, ordered: Vector[(A, Body.Chars)]): Vector[A] =
      @tailrec def fitting(rest: List[(A, Body.Chars)], spent: Long, done: Vector[A]): Vector[A] = rest match
        case (key, size) :: tail =>
          val chars: Count = Count.lift.carried(size)
          val next = spent + chars.size.toLong
          if next <= unwrap(budget) then fitting(tail, next, done :+ key) else done
        case Nil => done
      val chosen = fitting(ordered.toList, 0L, Vector.empty)
      if chosen.isEmpty then ordered.take(1).map(_._1) else chosen

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private val figureLink: Pattern = Pattern.compile("!\\[[^\\]]*\\]\\([^)]*figures/")
    private val canonicalTag: Pattern = Pattern.compile("^[a-z0-9][a-z0-9_]*$")
    private val yearShaped: Pattern = Pattern.compile("\\d{4}")

    private def of[F, D](from: F)(using Newtype.Lift[F, String, D]): String =
      val text: Text = lift.carried(from)
      unwrap(text)

    private[checks] def stored(citekeys: Vector[Citekey]): Set[String] = citekeys.map(of).toSet

    private[checks] def isStored(name: Edge.Name, stored: Set[String]): Boolean = stored.contains(of(name))

    private[checks] def form(name: Edge.Name): Form =
      if yearShaped.matcher(of(name)).find() then Form.CitekeyShaped else Form.Concept

    private[checks] def continuing(name: Edge.Name, citekeys: Vector[Citekey]): Vector[Citekey] =
      val prefix = s"${of(name)}_"
      citekeys.filter(citekey => of(citekey).startsWith(prefix)).sorted

    private[checks] def closest(name: Edge.Name, citekeys: Vector[Citekey], most: Suggestions): Vector[Citekey] =
      val target = of(name).trim.toLowerCase(Locale.ROOT)
      if target.isEmpty || most.most == 0 then Vector.empty
      else
        citekeys
          .flatMap { citekey =>
            val text = of(citekey).toLowerCase(Locale.ROOT)
            val shared = common(left = text, right = target, at = 0)
            if text == target then None
            else if text.startsWith(s"${target}_") then Some((0, text.length, of(citekey), citekey))
            else if text.startsWith(target) || target.startsWith(text) then Some((1, -shared, of(citekey), citekey))
            else if shared >= 4 then Some((2, -shared, of(citekey), citekey))
            else None
          }
          .sortBy((rank, length, text, _) => (rank, length, text))
          .take(most.most)
          .map((_, _, _, citekey) => citekey)

    @tailrec private def common(left: String, right: String, at: Int): Int =
      if at < left.length && at < right.length && left.charAt(at) == right.charAt(at) then
        common(left = left, right = right, at = at + 1)
      else at

    private[checks] def blank(summary: Option[Source.Summary]): Boolean = summary.forall(of(_).trim.isEmpty)

    private[checks] def blankRegion(region: Option[Finding.Region]): Boolean = region.forall(of(_).trim.isEmpty)

    private[checks] def key[F, D](from: F)(using Newtype.Lift[F, String, D]): Option[Text] =
      Some(of(from).trim.toLowerCase(Locale.ROOT)).filter(_.nonEmpty).map(carry)

    private[checks] def canonical(tag: Source.Tag): Boolean = canonicalTag.matcher(of(tag)).matches()

    private[checks] def normalised(tag: Source.Tag): Text =
      carry(
        of(tag).trim
          .toLowerCase(Locale.ROOT)
          .replaceAll("[\\s-]+", "_")
          .replaceAll("_+", "_")
          .stripPrefix("_")
          .stripSuffix("_")
      )

    private[checks] def piped(author: Source.Author): Boolean = of(author).contains("|")

    private[checks] def yearIn(citekey: Citekey): Option[Text] =
      val found = yearShaped.matcher(of(citekey))
      Option.when(found.find())(carry(found.group()))

    private[checks] def differs(written: Text, stored: Year): Boolean = unwrap(written) != s"$stored"

    private[checks] def chars(scan: Body.Text): Count = Count.of(of(scan).codePointCount(0, of(scan).length))

    private[checks] def figures(scan: Body.Text): Count = Count.of(figureLink.matcher(of(scan)).results().count().toInt)

    private[checks] def order[F, D](from: F)(using Newtype.Lift[F, String, D]): String = of(from)

  final case class Scanned(citekey: Citekey, chars: Count, chunks: Count, figures: Count)

  object Scanned:
    def of(citekey: Citekey, scan: Body.Text, body: Body): Scanned =
      Scanned(
        citekey = citekey,
        chars = Text.chars(scan),
        chunks = Count.of(body.chunks.size),
        figures = Text.figures(scan)
      )

  final case class Reindexed(sources: Count, chunks: Count, remaining: Count)

  final case class Fixed(resolved: Edge.Count, reindexed: Reindexed)

  def fixer: Creator =
    Creator.Automated(
      plugin = Creator.Part.Known(Creator.Plugin("library")),
      workflow = Creator.Part.Known(Creator.Workflow("check-fix")),
      agent = Creator.Part.Known(Creator.Agent.Code),
      surface = Creator.Part.Known(Creator.Surface.Internal)
    )

  trait Repository:
    def shelf(using ReadTx): Either[Problems, Shelf]
