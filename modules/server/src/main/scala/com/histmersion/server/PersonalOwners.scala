package com.histmersion.server

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.sources.{Source, SourceService}
import com.histmersion.util.identity.{Readables, RecordService, Referable, Referables}

final case class PersonalOwners(referables: Referables, readables: Readables)

object PersonalOwners:
  def of(sources: SourceService, records: RecordService): Either[Problems, PersonalOwners] =
    for
      referables <- Referables.of(Vector(Referable.Recorded(Source.Referable(sources), records)))
      readables <- Readables.of(Vector(Source.Readable(sources)))
    yield PersonalOwners(referables = referables, readables = readables)
