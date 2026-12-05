package com.histmersion.util.identity

import com.histmersion.domain.kernel.entity.Id
import java.time.{Clock, Instant, ZoneOffset}
import munit.FunSuite

abstract class RecordServiceContract extends FunSuite:
  protected def withService[A](kept: RecordServiceContract.Kept)(use: RecordService => A): A

  private def uid(low: Long): Id[Record] =
    Id.v7[Record](Instant.parse("2026-12-04T10:00:00Z"), Id.Random(high = 1L, low = low))

  private val removed = Referable.Removed.of(Clock.fixed(Instant.parse("2026-12-04T11:00:00.123456Z"), ZoneOffset.UTC))

  private val kept = RecordServiceContract.Kept(
    redirects = Vector(uid(1L) -> uid(2L), uid(2L) -> uid(3L), uid(5L) -> uid(6L)),
    tombstones = Vector(uid(3L) -> removed, uid(4L) -> removed, uid(9L) -> removed)
  )

  test("a uid's redirects are followed to the last record, with the tombstones of the asked and the reached"):
    withService(kept) { records =>
      assertEquals(
        records.fates(Set(uid(1L), uid(4L), uid(7L))),
        Right(
          Record.Fates(
            redirects = Map(uid(1L) -> uid(3L)),
            tombstones = Map(uid(3L) -> removed, uid(4L) -> removed)
          )
        )
      )
    }

  test("nothing asked, or nothing recorded of what is asked, has no fates"):
    withService(kept) { records =>
      assertEquals(records.fates(Set.empty), Right(Record.Fates.none))
      assertEquals(records.fates(Set(uid(8L))), Right(Record.Fates.none))
    }

object RecordServiceContract:
  final case class Kept(
      redirects: Vector[(Id[Record], Id[Record])],
      tombstones: Vector[(Id[Record], Referable.Removed)]
  )
