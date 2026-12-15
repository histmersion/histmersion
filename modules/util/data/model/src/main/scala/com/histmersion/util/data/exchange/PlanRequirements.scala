package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import kernel.Newtype
import util.identity.Record

import io.github.iltotore.iron.constraint.any.Pure

final case class PlanRequirements(
    input: MergePlanner.Input,
    rows: Vector[BundlePlan.Row],
    merge: PlanMerge,
    answers: PlanQuestions.Result,
    fates: Map[Id[Record], SourceFate]
):
  def lines: Vector[PlanQuestions.Text] = PlanRequirements.Text.lines(this)
  def information: Vector[PlanQuestions.Text] = PlanRequirements.Text.held(rows)

object PlanRequirements:
  private object Text extends Newtype[String, Pure]:
    private def raw[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(lift.carried(value))
    private def line(value: String): PlanQuestions.Text = PlanQuestions.Text.lift.carried(carry(value))
    def held(rows: Vector[BundlePlan.Row]): Vector[PlanQuestions.Text] =
      val counts = rows
        .filter(row => row.decision == BundlePlan.Decision.Held && row.line.kind != Kind.Source)
        .groupMapReduce(_.line.kind)(_ => 1)(_ + _)
        .toVector
        .sortBy(_._1.ordinal)
      Option
        .when(counts.nonEmpty)(
          line(
            counts
              .map { (kind, count) =>
                s"$count ${raw(kind.record)}${if count == 1 then "" else "s"}"
              }
              .mkString(
                ", "
              ) + " belong to sources still to be decided: they are matched inside the pair once it is merged"
          )
        )
        .toVector
    def lines(value: PlanRequirements): Vector[PlanQuestions.Text] =
      val local = value.input.runs.local.map(row => row.uid -> row).toMap
      val finalRows = value.rows.map(row => row.line.foreign -> row.line).toMap
      def left(pair: SourcePair): String = pair.leftSide
        .map(side => raw(side.label))
        .orElse(local.get(pair.left).map(row => raw(row.label)))
        .getOrElse(pair.left.toString)
      val sources = value.input.runs.foreign.filter(_.kind == Kind.Source).flatMap { source =>
        value.fates.get(source.foreign).toVector.flatMap {
          case SourceFate.Auto(pair) =>
            Vector(
              line(
                s"source ${raw(source.label)}: the same work as ${left(pair)} here (${raw(pair.basis)}) — folding the two into one is `merge apply`'s"
              )
            )
          case SourceFate.Gate(pair, issue) =>
            value.answers
              .decision(issue)
              .filter(_.kind == PlanQuestions.Alternative.Map)
              .toVector
              .map(choice =>
                line(
                  s"source ${raw(source.label)}: ${raw(issue)} decided ${raw(choice.wire)} — folding it into ${left(pair)} is `merge apply`'s"
                )
              )
          case SourceFate.Same(_, _) | SourceFate.Deleted | SourceFate.New => Vector.empty
        }
      }
      val owned = value.merge.requirements.collect { case PlanMerge.Requirement.Merge(foreign) =>
        val subject = finalRows.get(foreign).fold(foreign.toString)(row => s"${raw(row.kind.record)} ${raw(row.label)}")
        line(s"$subject: the bundle's and this collection's are merged into one — that is `merge apply`'s")
      }
      val renames = Option
        .when(value.merge.renames.exists(_.kind == Kind.Source))(
          line("citekeys given to resolve a collision (rename-left, rename-right) — that is `merge apply`'s")
        )
        .toVector
      val relabels = value.merge.requirements.collect { case PlanMerge.Requirement.Renumber(kind, from, to) =>
        line(s"${raw(kind.record)} ${raw(from)} → ${raw(to)}: a label taken here, renumbered — that is `merge apply`'s")
      }
      val pairKinds = Set(
        PlanQuestions.Kind.SameWork,
        PlanQuestions.Kind.DoiDiffers,
        PlanQuestions.Kind.YearDiffers,
        PlanQuestions.Kind.StatusDiffers,
        PlanQuestions.Kind.TitleDiffers,
        PlanQuestions.Kind.AuthorsDiffers,
        PlanQuestions.Kind.SummaryDiffers,
        PlanQuestions.Kind.NotesDiffers,
        PlanQuestions.Kind.PeriodDiffers,
        PlanQuestions.Kind.BodyDiffers,
        PlanQuestions.Kind.FindingNearDuplicate
      )
      val resolutions = value.answers.declaration.filter(_.condition.isEmpty).flatMap { resolved =>
        resolved.decision
          .filter(decision => !pairKinds(resolved.issue.kind) && !resolved.issue.importable(decision.choice.kind))
          .map(decision =>
            line(s"${raw(resolved.issue.id)} = ${raw(decision.choice.wire)}: carrying that out is `merge apply`'s")
          )
      }
      (sources ++ owned ++ renames ++ relabels ++ resolutions).distinct
