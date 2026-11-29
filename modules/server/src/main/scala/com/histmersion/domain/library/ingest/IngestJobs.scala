package com.histmersion
package domain.library.ingest
import com.histmersion.util.problem.Problems

import com.histmersion.domain.library.Citekey
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.util.database.WritePermit
import com.histmersion.domain.Creator

trait IngestJobs:
  def enqueue(copy: Option[FetchedCopy], citekey: Citekey, meta: IngestMeta)(using
      WritePermit
  )(using Creator.New): Either[Problems, IngestOutcome]
