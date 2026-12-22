package com.histmersion
package server

import domain.automation.agents.{RunPrograms, RunService}
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

final class RunStarters extends RunPrograms.Principals:
  def starter(record: RunService.Record): Either[Problems, Principal] = record.row.starter match
    case Some(principal @ (Principal.Local | Principal.Person(_) | Principal.System(_))) => Right(principal)
    case Some(Principal.Anonymous) | None                                                =>
      Left(NonEmptyVector.one(RunPrograms.Refused.StarterMissing(record.row.id)))
