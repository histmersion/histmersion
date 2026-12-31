package com.histmersion
package server

import domain.kernel.problem.Problems
import util.identity.{Readable, Readables, RecordService, Referable, Referables}

final case class PersonalOwners(referables: Referables, readables: Readables)

object PersonalOwners:
  final case class Targets(owners: Vector[Referable.Owner], referables: Vector[Referable], readables: Vector[Readable])

  object Targets:
    def owned(owners: Vector[Referable.Owner], readables: Vector[Readable]): Targets =
      Targets(owners, Vector.empty, readables)

    def referable(referable: Referable): Targets = Targets(Vector.empty, Vector(referable), Vector.empty)

  def of(targets: Vector[Targets], records: RecordService): Either[Problems, PersonalOwners] =
    for
      referables <- Referables.of(
        targets.flatMap(_.owners).map(owner => Referable.Recorded(owner, records)) ++ targets.flatMap(_.referables)
      )
      readables <- Readables.of(targets.flatMap(_.readables))
    yield PersonalOwners(referables = referables, readables = readables)
