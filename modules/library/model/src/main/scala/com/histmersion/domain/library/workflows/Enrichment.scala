package com.histmersion
package domain.library.workflows

import domain.kernel.time.Period
import domain.library.findings.Finding
import domain.library.sources.{Body, Patch as SourcePatch, Source}
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Interval

import java.text.Normalizer
import java.util.Locale

import scala.annotation.tailrec
import scala.math.{abs, ceil, max, round}

object Enrichment:
  final case class Patch(patch: SourcePatch, checkpoint: EnrichSource.Patched)

  object Patch:
    def of(
        loaded: EnrichSource.Loaded,
        classified: EnrichmentCheck.Classified,
        findings: Vector[Finding.Input],
        notes: Source.Notes
    ): Patch =
      val status = Option.when(
        loaded.status == Source.Status.Unassessed &&
          (classified.status == Source.Status.Current || classified.status == Source.Status.Foundational)
      )(classified.status)
      val tags = classified.tags.filterNot(loaded.tags.contains).distinct
      val patch = SourcePatch(
        metadata = SourcePatch.Metadata.unchanged.modify(_.status).setTo(status),
        summary = Option.when(loaded.hasSummary == EnrichSource.Filled.No)(classified.summary),
        body = None,
        notes = Option.when(loaded.hasNotes == EnrichSource.Filled.No)(notes),
        topics = merged(have = loaded.topics, added = classified.topics),
        regions = merged(have = loaded.regions, added = classified.regions),
        period = classified.period
          .filter(_ => loaded.hasPeriod == EnrichSource.Filled.No)
          .fold[SourcePatch.Edit[Period]](SourcePatch.Edit.Kept)(SourcePatch.Edit.Replaced(_)),
        tags = Option.when(tags.nonEmpty)(SourcePatch.Tags(add = tags, remove = Vector.empty, replace = None)),
        findings = Option.when(findings.nonEmpty)(SourcePatch.Findings(findings, Vector.empty, None)),
        edges = None,
        expected = Some(loaded.updatedAt)
      )
      val proposal = Option.when(
        status.isEmpty && classified.status != Source.Status.Unassessed &&
          classified.status != loaded.status
      )(Text.proposal(classified))
      val fields = Vector(
        status.map(_ => EnrichmentCheck.Text("status")),
        patch.summary.map(_ => EnrichmentCheck.Text("summary")),
        patch.notes.map(_ => EnrichmentCheck.Text("notes")),
        patch.topics.map(_ => EnrichmentCheck.Text("topics")),
        patch.regions.map(_ => EnrichmentCheck.Text("regions")),
        Option.when(patch.period != SourcePatch.Edit.Kept)(EnrichmentCheck.Text("period")),
        patch.tags.map(_ => EnrichmentCheck.Text("tags")),
        patch.findings.map(_ => Text.findings(findings))
      ).flatten
      Patch(patch, EnrichSource.Patched(EnrichmentCheck.Count.of(findings), fields, proposal))

    private def merged[A](have: Vector[A], added: Vector[A]): Option[Vector[A]] =
      Option.when(added.exists(value => !have.contains(value)))((have ++ added).distinct)

    private object Text extends Newtype[String, Pure]:
      def findings(values: Vector[Finding.Input]): EnrichmentCheck.Text =
        EnrichmentCheck.Text.lift.carried(carry(s"${values.size.toString} finding(s)"))
      def proposal(classified: EnrichmentCheck.Classified): EnrichmentCheck.Text =
        EnrichmentCheck.Text.lift.carried(
          carry(
            s"${classified.status.toString.toLowerCase(Locale.ROOT)}: ${unwrap(lift.carried(classified.statusEvidence))}"
          )
        )

  final case class Window(index: Window.Index, heading: Option[Window.Heading], text: Body.Text) derives CanEqual

  object Window:
    type Index = Index.T
    object Index extends Newtype[Int, Pure]:
      private[Window] def of(index: Int): Index = carry(index)
    type Heading = Heading.T
    object Heading extends Newtype[String, Pure]:
      private[Window] def of(text: String): Heading = carry(text)
    type Chars = Chars.T
    object Chars extends Newtype[Int, Pure]:
      private[Window] def size(chars: Chars): Int = unwrap(chars).max(500)
    type Count = Count.T
    object Count extends Newtype[Int, Pure]:
      private[Window] def size(count: Count): Int = unwrap(count).max(1)

    def split(body: Body.Text, chars: Chars, count: Count): Vector[Window] =
      Text.split(body, chars, count)

    private object Text extends Newtype[String, Pure]:
      def split(body: Body.Text, chars: Chars, count: Count): Vector[Window] =
        val size = Chars.size(chars)
        val paragraphs = unwrap(lift.carried(body))
          .split("\\n\\s*\\n")
          .toVector
          .map(_.trim)
          .filter(_.nonEmpty)
          .flatMap(_.grouped(size))
        @tailrec def grouped(
            remaining: List[String],
            done: Vector[(Option[Heading], Text.T)],
            text: Text.T,
            heading: Option[Heading],
            last: Option[Heading]
        ): Vector[(Option[Heading], Text.T)] = remaining match
          case Nil               => if unwrap(text).isEmpty then done else done :+ (heading -> text)
          case paragraph :: rest =>
            val current = paragraph.linesIterator
              .nextOption()
              .flatMap(line =>
                "^#{1,6}\\s+(.+)$".r
                  .findFirstMatchIn(line)
                  .flatMap(found => Option(found.group(1)).map(value => Heading.of(value.trim)))
              )
              .orElse(last)
            val pending = unwrap(text)
            if pending.isEmpty then grouped(rest, done, carry(paragraph), heading = current, last = current)
            else if pending.length + paragraph.length + 2 <= size then
              grouped(rest, done, carry(s"$pending\n\n$paragraph"), heading = heading, last = current)
            else grouped(rest, done :+ (heading -> text), carry(paragraph), heading = current, last = current)
        val windows = grouped(paragraphs.toList, Vector.empty, carry(""), heading = None, last = None)
        val most = Count.size(count)
        val selected = if windows.size <= most then windows
        else if most == 1 then windows.take(1)
        else
          Vector
            .tabulate(most)(index => windows(round(index.toDouble * (windows.size - 1) / (most - 1)).toInt))
            .distinct
        selected.zipWithIndex.map { case ((heading, text), index) =>
          Window(Index.of(index + 1), heading, Body.Text.lift.carried(text))
        }

  enum Presence derives CanEqual:
    case Verbatim, Fuzzy, Missing

  final case class Matched(presence: Presence, ratio: Ratio) derives CanEqual

  type Ratio = Ratio.T
  object Ratio extends Newtype[Double, Pure]:
    private[library] def decimal(value: Ratio): BigDecimal = BigDecimal(unwrap(value))
    private[Enrichment] def of(value: Double): Ratio = carry(value)
    private[Enrichment] def accepts(ratio: Ratio, minimum: Minimum): Boolean =
      unwrap(ratio) >= unwrap(lift.carried(minimum))

  type Minimum = Minimum.T
  object Minimum extends Newtype[Double, Interval.Closed[0.0, 1.0]]

  type Quote = Quote.T
  object Quote extends Newtype[String, Pure]:
    def normalized(quote: Quote): Quote = carry(normalize(unwrap(quote)))

    def matched(quote: Quote, body: Body.Text, minimum: Minimum): Matched =
      val query = normalize(unwrap(quote))
      val text = normalize(unwrap(lift.carried(body)))
      if query.isEmpty then Matched(Presence.Missing, Ratio(0.0))
      else if text.contains(query) then Matched(Presence.Verbatim, Ratio(1.0))
      else
        val words = tokens(query)
        if words.size < 4 then Matched(Presence.Missing, Ratio(0.0))
        else
          val corpus = tokens(text)
          val heads = words.take(3)
          val width = ceil(words.size * 1.3).toInt + 3
          val best = corpus.indices.iterator
            .filter(index => heads.exists(word => similar(query = word, candidate = corpus(index))))
            .map { anchor =>
              val from = (anchor - 3).max(0)
              subsequence(query = words, body = corpus.slice(from, from + width)).toDouble / words.size
            }
            .foldLeft(0.0)(max)
          val ratio = Ratio.of(best)
          Matched(if Ratio.accepts(ratio, minimum) then Presence.Fuzzy else Presence.Missing, ratio)

    private def normalize(text: String): String =
      val characters = Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).flatMap {
        case '\u00ad'                                => ""
        case 'æ'                                     => "ae"
        case 'œ'                                     => "oe"
        case '‘' | '’' | '‚' | '‛' | '′' | '`'       => "'"
        case '“' | '”' | '„' | '‟' | '″' | '«' | '»' => "\""
        case '‐' | '‑' | '‒' | '–' | '—' | '―' | '−' => "-"
        case '*' | '_' | '#' | '>' | '|'             => " "
        case character                               => character.toString
      }
      characters.replaceAll("(\\w)-[ \\t]*\\r?\\n[ \\t]*(\\w)", "$1$2").replaceAll("\\s+", " ").trim

    private def tokens(text: String): Vector[String] = text.split("[^\\p{L}\\p{N}']+").toVector.filter(_.nonEmpty)

    private def similar(query: String, candidate: String): Boolean =
      if query == candidate then true
      else if query.length.min(candidate.length) < 4 || abs(query.length - candidate.length) > 1 then false
      else if query.length == candidate.length then query.indices.count(index => query(index) != candidate(index)) <= 1
      else
        val (shorter, longer) = if query.length < candidate.length then (query, candidate) else (candidate, query)
        @tailrec def scan(at: Int, skipped: Boolean): Boolean =
          val offset = if skipped then 1 else 0
          if at >= shorter.length then true
          else if shorter(at) == longer(at + offset) then scan(at + 1, skipped)
          else if skipped then false
          else scan(at, skipped = true)
        scan(0, skipped = false)

    private def subsequence(query: Vector[String], body: Vector[String]): Int =
      @tailrec def rows(remaining: List[String], previous: Vector[Int]): Vector[Int] = remaining match
        case Nil          => previous
        case word :: rest =>
          @tailrec def columns(index: Int, current: Vector[Int]): Vector[Int] =
            if index >= body.size then current
            else
              val next = if similar(query = word, candidate = body(index)) then previous(index) + 1
              else max(previous(index + 1), current.lastOption.getOrElse(0))
              columns(index + 1, current :+ next)
          rows(rest, columns(0, Vector(0)))
      rows(query.toList, Vector.fill(body.size + 1)(0)).lastOption.getOrElse(0)
