package com.histmersion.domain.library.sources

import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.findings.Finding
import com.histmersion.kernel.Newtype
import com.histmersion.util.nonempty.NonEmptyVector
import io.github.iltotore.iron.constraint.any.Pure
import java.util.Locale
import scala.util.matching.Regex

final case class Rename private (from: Citekey, to: Citekey):
  def finding(id: Finding.Id): Option[Finding.Id] = id.renamed(from = from, to = to)

  def shortForms: Vector[Citekey] = from.shortForms

  def needle: Rename.Needle = Rename.Needle.of(from)

  def target(shorts: Set[Citekey])(link: Citekey): Option[Citekey] =
    Option.when(link == from || shorts.contains(link))(to)

object Rename:
  def of(from: Citekey, to: Citekey): Either[Problems, Rename] =
    if to == from then Left(NonEmptyVector.one(Problem.Same(to)))
    else if !to.linkShaped then Left(NonEmptyVector.one(Problem.NotLinkShaped(to)))
    else Right(new Rename(from = from, to = to))

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def zero: Count = carry(0)

    private[library] def of(rows: Int): Count = carry(rows)

    extension (count: Count) def +(other: Count): Count = carry(unwrap(count) + unwrap(other))

    def total(counts: Vector[Count]): Count = counts.foldLeft(zero)(_ + _)

  type Needle = Needle.T
  object Needle extends Newtype[String, Pure]:
    def of(citekey: Citekey): Needle =
      val whole: Needle = lift.carried(citekey)
      carry(unwrap(whole).takeWhile(_ != '_'))

    extension (needle: Needle) private[Rename] def text: String = unwrap(needle)

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private val link: Regex = """(!?)\\?\[\\?\[([^\[\]\n]+?)\\?\]\\?\]""".r
    private val slug: Regex = """[a-z0-9][a-z0-9_.-]*""".r

    extension (text: Text)
      def retargeted(to: Citekey -> Option[Citekey]): Retargeted[Text] =
        val written = unwrap(text)
        def moved(found: Regex.Match): Option[(String, Citekey)] =
          for
            raw <- Option(found.group(2))
            if !Option(found.group(1)).exists(_.nonEmpty)
            next <- target(raw).flatMap(to)
          yield (raw, next)
        val count = link.findAllMatchIn(written).count(moved(_).isDefined)
        if count == 0 then Retargeted(text, Count.zero)
        else
          val replaced = link.replaceSomeIn(
            written,
            found =>
              moved(found).map { (raw, next) =>
                val matched = written.substring(found.start, found.end)
                val name = raw.takeWhile(char => char != '|' && char != '#')
                val lead = name.takeWhile(_.isWhitespace)
                val trail = name.reverse.takeWhile(_.isWhitespace).reverse
                val key: Text = lift.carried(next)
                val rewritten = lead + unwrap(key) + trail + raw.drop(name.length)
                val (start, end) = (found.start(2) - found.start, found.end(2) - found.start)
                Regex.quoteReplacement(matched.take(start) + rewritten + matched.drop(end))
              }
          )
          Retargeted(carry(replaced), Count.of(count))

      private[library] def mentions(needle: Needle): Boolean =
        unwrap(text).toLowerCase(Locale.ROOT).contains(needle.text)

    private def target(raw: String): Option[Citekey] =
      val name = raw.takeWhile(_ != '|').takeWhile(_ != '#').trim.toLowerCase(Locale.ROOT)
      Option.when(slug.matches(name))(carry(name)).flatMap(found => Citekey.lift.parsed(found).toOption)

  final case class Retargeted[T](text: T, links: Count)

  final case class Retext(citekey: Citekey, summary: Option[Source.Summary], notes: Option[Source.Notes])

  object Retext:
    def of(rename: Rename, shorts: Set[Citekey])(mentioning: Source.Mentioning): Option[(Retext, Count)] =
      val to = rename.target(shorts)
      val summarised = mentioning.summary.map(text => Text.lift.carried(text).retargeted(to))
      val noted = mentioning.notes.map(text => Text.lift.carried(text).retargeted(to))
      val links = Count.total(summarised.map(_.links).toVector ++ noted.map(_.links).toVector)
      Option.when(links != Count.zero)(
        Retext(
          citekey = mentioning.citekey,
          summary = summarised.map(moved => Source.Summary.lift.carried(moved.text)),
          notes = noted.map(moved => Source.Notes.lift.carried(moved.text))
        ) -> links
      )

  final case class Done(
      source: Source,
      from: Citekey,
      findings: Count,
      retexted: Vector[Retext],
      links: Count,
      promoted: Count,
      referred: Source.Referrer.Renamed
  )

  enum Problem extends KernelProblem derives CanEqual:
    case Same(citekey: Citekey)
    case NotLinkShaped(citekey: Citekey)
    case Taken(citekey: Citekey)
    case Aliased(name: Citekey, other: Citekey)
    case Collides(id: Finding.Id, citekey: Citekey)

    def outcome: Outcome = this match
      case Same(_)          => Outcome.Usage
      case NotLinkShaped(_) => Outcome.Usage
      case Taken(_)         => Outcome.Conflict
      case Aliased(_, _)    => Outcome.Conflict
      case Collides(_, _)   => Outcome.Conflict
