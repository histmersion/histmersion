package com.histmersion
package domain.automation.agents

import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

final class RunStarters(kinds: Vector[ManagerKindDefinition]) extends RunPrograms.Principals:
  def starter(record: RunService.Record): Either[Problems, Principal] = record.row.starter match
    case Some(principal @ (Principal.Local | Principal.Person(_) | Principal.System(_))) => Right(principal)
    case Some(Principal.Anonymous)                                                       => Left(missing(record))
    case None                                                                            =>
      record.row.specification.manager match
        case None    => Right(Principal.Local)
        case Some(_) => RunStarters.managed(kinds, record.row.pipeline).toRight(missing(record))

  private def missing(record: RunService.Record): Problems =
    NonEmptyVector.one(RunPrograms.Refused.StarterMissing(record.row.id))

object RunStarters:
  def managed(kinds: Vector[ManagerKindDefinition], pipeline: RunJobs.Pipeline): Option[Principal] =
    kinds.filter(_.items.exists(item => starts(item.work, pipeline))).map(_.actsAs).distinct match
      case Vector(role) => Some(Principal.System(role))
      case _            => None

  private def starts(work: ManagerKindDefinition.Work, pipeline: RunJobs.Pipeline): Boolean = work match
    case ManagerKindDefinition.Work.Pipeline(workflow) => RunJobs.Pipeline.lift.rewrapped(workflow) == pipeline
    case ManagerKindDefinition.Work.Runless            => false
