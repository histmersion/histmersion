package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.events.Event
import domain.catalogue.places.CatalogueState
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.data.exchange.{Bundle, Carried}
import util.database.{Instance, SharedState, TestDatabase}
import util.database.Sql.written
import util.identity.{Origin, Record}

import com.augustnagro.magnum.sql
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.UUID

final class AttestationExchangeSuite extends FunSuite:
  private enum Twin(val label: String):
    case Memory extends Twin("memory")
    case Postgres extends Twin("postgres")

  private val origin = Id.of[Origin](UUID.fromString("00000000-0000-7000-8000-000000000001"))
  private val uid = Id.of[Record](UUID.fromString("00000000-0000-7000-8000-0000000000a1"))
  private val created = Bundle.Time.now(Clock.fixed(Instant.parse("2026-01-02T03:04:05Z"), ZoneOffset.UTC))
  private val later = Bundle.Time.now(Clock.fixed(Instant.parse("2026-01-02T03:05:05Z"), ZoneOffset.UTC))

  private val recorded = AttestationExchange.Recorded(
    Attestation(
      id = Attestation.Id.lifted(0L),
      citekey = Event.Citekey("zz_src"),
      targetType = Attestation.TargetType.Place,
      targetId = Attestation.TargetId("zz_hill"),
      quote = Some(Attestation.Quote("the hill")),
      charStart = Some(Attestation.CharStart(4)),
      charEnd = Some(Attestation.CharEnd(12)),
      chunkOrd = Some(Attestation.ChunkOrd(0))
    ),
    Carried.Mark(uid, origin, created, Creator.Unattributed(Creator.Surface.Rest)),
    created
  )

  private def withWorld[A](twin: Twin)(
      use: (
          AttestationExchange,
          [B] => (ReadTx ?=> Either[Problems, B]) => Either[Problems, B],
          [B] => (WriteTx ?=> Either[Problems, B]) => Either[Problems, B]
      ) => A
  ): A =
    twin match
      case Twin.Memory =>
        use(
          AttestationExchange.InMemory(SharedState(CatalogueState.empty)),
          [B] => (work: ReadTx ?=> Either[Problems, B]) => work(using new ReadTx {}),
          [B] => (work: WriteTx ?=> Either[Problems, B]) => work(using new WriteTx {})
        )
      case Twin.Postgres =>
        TestDatabase.scratch("m8_attestation_exchange", collation = TestDatabase.Collation.Linguistic) { settings =>
          TestDatabase.opened(settings, Instance.Holder("attestation-exchange")) { database =>
            val _ = database.migrate().fold(problems => fail(problems.toString), identity)
            val _ = database.transactor.write {
              val _ = sql"""INSERT INTO sources (citekey, title, creator)
                VALUES ('zz_src', 'Source', '{"kind":"unattributed","surface":"rest"}')""".update.written
              Right(())
            }
            use(
              AttestationExchange(PostgresAttestationExchange()),
              [B] => (work: ReadTx ?=> Either[Problems, B]) => database.transactor.snapshot(work),
              [B] => (work: WriteTx ?=> Either[Problems, B]) => database.transactor.write(work)
            )
          }
        }

  Twin.values.foreach { twin =>
    test(s"${twin.label}: a merge re-anchors a local attestation and stamps it as changed"):
      withWorld(twin) { (exchange, read, write) =>
        assertEquals(write(exchange.imported(Vector(recorded))), Right(()))
        val position = AttestationExchange.Position(
          charStart = Some(Attestation.CharStart(20)),
          charEnd = Some(Attestation.CharEnd(28)),
          chunkOrd = Some(Attestation.ChunkOrd(2))
        )
        assertEquals(write(exchange.anchored(uid, position, later)), Right(()))
        val stored = read(exchange.records(Bundle.Scope(None), None, Bundle.PageSize(10)))
          .fold(problems => fail(problems.toString), identity)
        assertEquals(
          stored.map(value =>
            (value.attestation.charStart, value.attestation.charEnd, value.attestation.chunkOrd, value.mark.updated)
          ),
          Vector((position.charStart, position.charEnd, position.chunkOrd, later))
        )
        assertEquals(stored.map(_.attestation.quote), Vector(recorded.attestation.quote))
        assertEquals(
          read(exchange.records(Bundle.Scope(Some(created)), None, Bundle.PageSize(10))).map(_.map(_.mark.uid)),
          Right(Vector(uid))
        )
      }

    test(s"${twin.label}: re-anchoring is idempotent and an absent record changes nothing"):
      withWorld(twin) { (exchange, read, write) =>
        assertEquals(write(exchange.imported(Vector(recorded))), Right(()))
        val position = AttestationExchange.Position(charStart = None, charEnd = None, chunkOrd = None)
        assertEquals(write(exchange.anchored(uid, position, later)), Right(()))
        val once = read(exchange.records(Bundle.Scope(None), None, Bundle.PageSize(10)))
        assertEquals(write(exchange.anchored(uid, position, later)), Right(()))
        assertEquals(read(exchange.records(Bundle.Scope(None), None, Bundle.PageSize(10))), once)
        val absent = Id.of[Record](UUID.fromString("00000000-0000-7000-8000-0000000000b2"))
        assertEquals(write(exchange.anchored(absent, position, later)), Right(()))
        assertEquals(read(exchange.records(Bundle.Scope(None), None, Bundle.PageSize(10))), once)
      }

    test(s"${twin.label}: removing an attestation answers its origin once, for its tombstone"):
      withWorld(twin) { (exchange, read, write) =>
        assertEquals(write(exchange.imported(Vector(recorded))), Right(()))
        assertEquals(write(exchange.removed(uid)), Right(Some(origin)))
        assertEquals(read(exchange.records(Bundle.Scope(None), None, Bundle.PageSize(10))), Right(Vector.empty))
        assertEquals(write(exchange.removed(uid)), Right(None))
      }
  }
