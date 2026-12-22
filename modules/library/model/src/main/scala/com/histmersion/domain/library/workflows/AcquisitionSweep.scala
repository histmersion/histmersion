package com.histmersion
package domain.library.workflows

import domain.automation.agents.RunSteps
import domain.automation.subjects.Goal
import domain.kernel.time.Year
import domain.library.acquisition.{Candidate, Work, Worklist}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

object AcquisitionSweep:
  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private def text[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(lift.carried(value))
    private[AcquisitionSweep] def trimmed(value: Text): Text = carry(unwrap(value).trim)
    private[AcquisitionSweep] def warning(doi: Text): Text =
      carry(s"rank: dropped — DOI ${unwrap(doi)} is not a listed candidate")
    private[AcquisitionSweep] def feedback(warnings: Vector[Text]): RunSteps.Feedback =
      RunSteps.Feedback.lift.carried(carry(warnings.map(unwrap).mkString("; ")))
    private[AcquisitionSweep] def shortened(summary: Work.Abstract, maximum: Limit): Text =
      carry(unwrap(lift.carried(summary)).take(Limit.count(maximum)))
    private[AcquisitionSweep] def acquire(value: Offered, goal: Goal.Slug, why: Text): Worklist.Text =
      val who =
        value.authors.headOption.map(author => s"${text(author)}${if value.authors.size > 1 then " et al." else ""}")
      val head = (who.toVector ++ value.year.map(year => s"(${year.rawValue.toString})")).mkString(" ")
      val access = if value.access == Candidate.OpenAccess.Open then " (open access)" else ""
      val reason = Option.when(unwrap(why).nonEmpty)(s": ${unwrap(why)}")
      Worklist.Text.lift.carried(
        carry(
          (Vector(
            s"${if head.isEmpty then "" else s"$head. "}${text(value.title)}. https://doi.org/${text(value.doi)}$access — for goal ${text(goal)}"
          ) ++ reason).mkString
        )
      )

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]:
    private[AcquisitionSweep] def count(limit: Limit): Int = unwrap(limit).max(0)
    def first[A](limit: Limit, values: Vector[A]): Vector[A] = values.take(count(limit))

  final case class Bounds(candidates: Limit, authors: Limit, abstractChars: Limit)
  final case class Found(query: Text, work: Work)
  final case class Offered(
      doi: Work.Doi,
      title: Work.Title,
      year: Option[Year],
      authors: Vector[Work.Author],
      venue: Option[Work.Venue],
      access: Candidate.OpenAccess,
      query: Text,
      summary: Option[Text]
  ) derives CanEqual
  enum LeftOut derives CanEqual:
    case NoDoi, Retracted, InCorpus, AlreadyQueued, OverLimit
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def of[A](values: Vector[A]): Count = carry(values.size)
  final case class Skipped(reason: LeftOut, count: Count) derives CanEqual
  final case class Discovered(offered: Vector[Offered], skipped: Vector[Skipped]) derives CanEqual

  def discover(found: Vector[Found], corpus: Set[Work.Doi], queued: Set[Work.Doi], bounds: Bounds): Discovered =
    val classified = found.map { row =>
      row.work.candidateDoi match
        case None                                                    => Left(LeftOut.NoDoi)
        case Some(_) if row.work.standing == Work.Standing.Retracted => Left(LeftOut.Retracted)
        case Some(doi) if corpus.contains(doi)                       => Left(LeftOut.InCorpus)
        case Some(doi) if queued.contains(doi)                       => Left(LeftOut.AlreadyQueued)
        case Some(doi)                                               =>
          Right(
            Offered(
              doi,
              row.work.title.getOrElse(Work.Title.lift.carried(doi)),
              row.work.year,
              Limit.first(bounds.authors, row.work.authors),
              row.work.venue,
              if row.work.access == Work.Access.Open then Candidate.OpenAccess.Open else Candidate.OpenAccess.Closed,
              row.query,
              row.work.summary.map(Text.shortened(_, bounds.abstractChars))
            )
          )
    }
    val unique = classified.flatMap(_.toOption).distinctBy(_.doi)
    val kept = Limit.first(bounds.candidates, unique)
    val reasons = classified.flatMap(_.left.toOption) ++ unique.drop(kept.size).map(_ => LeftOut.OverLimit)
    Discovered(
      kept,
      LeftOut.values.toVector.flatMap { reason =>
        val rows = reasons.filter(_ == reason)
        Option.when(rows.nonEmpty)(Skipped(reason, Count.of(rows)))
      }
    )

  final case class Pick(doi: Text, why: Text) derives CanEqual
  final case class Ranking(picks: Vector[Pick]) derives CanEqual
  final case class Picked(candidate: Offered, why: Text) derives CanEqual:
    def acquire(goal: Goal.Slug): Worklist.Text = Text.acquire(candidate, goal, why)
  final case class Checked(picks: Vector[Picked], warnings: Vector[Text]) derives CanEqual

  def check(answer: Ranking, offered: Vector[Offered], round: RunSteps.Round): Either[RunSteps.Feedback, Checked] =
    val parsed = answer.picks.map(pick =>
      pick -> Work.Doi.parsed(Work.Written.lift.carried(pick.doi)).flatMap(doi => offered.find(_.doi == doi))
    )
    val warnings = parsed.collect { case (pick, None) => Text.warning(pick.doi) }
    if warnings.nonEmpty && round == RunSteps.Round.More then Left(Text.feedback(warnings))
    else
      Right(
        Checked(
          parsed
            .collect { case (pick, Some(candidate)) => Picked(candidate, Text.trimmed(pick.why)) }
            .distinctBy(_.candidate.doi),
          warnings
        )
      )
