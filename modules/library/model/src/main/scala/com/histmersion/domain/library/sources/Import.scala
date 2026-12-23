package com.histmersion.domain.library.sources

import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.findings.Finding
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import java.time.{Clock, Instant, ZoneOffset}

final case class Import(
    citekey: Citekey,
    put: Put,
    edited: Option[Import.Edited],
    numbered: Vector[Option[Finding.Id]]
):
  private[sources] def stale(stored: Source): Boolean =
    edited.exists(at => summon[Ordering[Source.Time]].gteq(stored.updated, at.followed))

object Import:
  type Edited = Edited.T
  object Edited extends Newtype[Long, Pure]:
    extension (edited: Edited)
      private[sources] def followed: Source.Time =
        Source.Time.of(Clock.fixed(Instant.ofEpochMilli(unwrap(edited)).plusMillis(1), ZoneOffset.UTC))

  enum Done derives CanEqual:
    case Written(source: Source)
    case Skipped(citekey: Citekey)
