package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import scala.caps.SharedCapability

trait MergePlans extends SharedCapability:
  def planFile(input: Bundle.Input^, resolutions: MergePlans.Resolutions, settings: MergeSettings)(using
      Granted.SettingsRead
  ): Either[Problems, MergePlanner.Result]

object MergePlans:
  final case class Resolutions(
      answers: Vector[PlanQuestions.Answer],
      editions: Option[PlanQuestions.Editions],
      bundle: Option[Id[Bundle]] = None
  ) derives CanEqual:
    def checked(actual: Id[Bundle]): Either[Problems, Unit] =
      if bundle.exists(_ != actual) then Left(NonEmptyVector.one(Resolution.Refused.BundleMismatch(actual)))
      else Right(())

  trait Reader extends SharedCapability:
    def read[A](input: Bundle.Input^)(work: (Opened^ -> Either[Problems, A])^): Either[Problems, A]

  trait Opened extends ImportBindings.Blobs:
    def digest: Bundle.Digest
    def manifest: Bundle.Manifest
    def entries: Vector[PlanMerge.Entry]
    def problems: Vector[Problems]
    def notes: Vector[PlanQuestions.Text] = Vector.empty
    def texts(digests: Set[Bundle.Digest]): Either[Problems, Map[Bundle.Digest, Diff3.Text]]

  def apply(planner: MergePlanner, snapshots: MergePlanner.Snapshots, reader: Reader): MergePlans =
    Implementation(planner, snapshots, reader)

  final private class Implementation(planner: MergePlanner, snapshots: MergePlanner.Snapshots, reader: Reader)
      extends MergePlans:
    def planFile(input: Bundle.Input^, resolutions: Resolutions, settings: MergeSettings)(using
        Granted.SettingsRead
    ): Either[Problems, MergePlanner.Result] = reader.read(input) { opened =>
      val request = MergePlanner.Request(
        opened.manifest,
        opened.entries,
        resolutions.answers,
        resolutions.editions,
        settings,
        problems = opened.problems,
        notes = opened.notes
      )
      for
        needed <- snapshots.texts(request)
        bodies <- opened.texts(needed)
        result <- planner.plan(request.modify(_.bodies).setTo(bodies))
      yield result
    }

  final class InMemory(planner: MergePlanner, snapshots: MergePlanner.Snapshots, reader: Reader) extends MergePlans:
    private val service = Implementation(planner, snapshots, reader)
    def planFile(input: Bundle.Input^, resolutions: Resolutions, settings: MergeSettings)(using
        Granted.SettingsRead
    ): Either[Problems, MergePlanner.Result] = service.planFile(input, resolutions, settings)
