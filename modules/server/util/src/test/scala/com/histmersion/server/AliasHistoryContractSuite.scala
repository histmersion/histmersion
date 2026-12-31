package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.db.NewtypeDb.given
import util.data.exchange.Bundle
import util.database.{Instance, SharedMemory, SharedTransactor, TestDatabase}
import util.database.Sql.written
import util.identity.{Alias, IdentityExchange, Origin, PostgresAliasHistory, PostgresIdentityExchange, Record}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.UUID

final class AliasHistoryContractSuite extends FunSuite:
  private enum Twin:
    case Database, Memory
  private given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Internal))
  private def uid(value: Long): Id[Record] = Id.of[Record](UUID(0L, value))
  private def merge(value: Long): Id[Alias.Merge] = Id.of[Alias.Merge](UUID(1L, value))
  private def at: Record.Time =
    Record.Time.lift.carried(Bundle.Time.now(Clock.fixed(Instant.parse("2026-12-15T12:13:14Z"), ZoneOffset.UTC)))
  private def alias(retired: Long, current: Long, parent: Option[Id[Alias.Merge]]): Alias =
    Alias(retired = uid(retired), current = uid(current), Record.Kind("source"), parent, at)
  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)

  private def fixture(twin: Twin)(work: (IdentityExchange, Alias.History, SharedTransactor) => Unit): Unit = twin match
    case Twin.Memory =>
      val memory = SharedMemory()
      val state = memory.cell(IdentityExchange.State.empty)
      work(IdentityExchange.InMemory(state), Alias.History.InMemory(state), memory)
    case Twin.Database =>
      TestDatabase.scratch("alias-history") { settings =>
        TestDatabase.opened(settings, Instance.Holder("alias-history")) { database =>
          val _ = accepted(database.migrate())
          val _ = accepted(database.transactor.write {
            val bundle = Id.of[Bundle](UUID(0L, 7L))
            val from = Id.of[Origin](UUID(0L, 9L))
            val digest = Bundle.Digest("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
            val report = SeedJson(
              """{"bundleId":"00000000-0000-0000-0000-000000000007","from":{"id":"00000000-0000-0000-0000-000000000009"},"applied":true,"dryRun":false,"blobs":0,"counts":[],"conflicts":[],"problems":[],"notes":[]}"""
            )
            Vector(merge(1L), merge(2L)).foreach { id =>
              val _ =
                sql"INSERT INTO merges(id, bundle_id, bundle_sha256, from_instance, report) VALUES ($id, $bundle, $digest, $from, $report::jsonb)".update.written
            }
            Right(())
          })
          work(
            IdentityExchange(database.transactor, PostgresIdentityExchange()),
            Alias.History(database.transactor, PostgresAliasHistory()),
            database.transactor
          )
        }
      }

  Twin.values.foreach { twin =>
    test(s"${twin.toString}: alias history includes both directions in unsigned UUID order"):
      fixture(twin) { (writer, history, _) =>
        val first = alias(retired = 1L, current = 7L, Some(merge(1L)))
        val high = alias(retired = Long.MinValue, current = 7L, Some(merge(1L)))
        val outgoing = alias(retired = 7L, current = 9L, None)
        Vector(high, outgoing, first, alias(retired = 2L, current = 8L, Some(merge(2L)))).foreach(value =>
          assertEquals(writer.redirect(value), Right(()))
        )
        assertEquals(accepted(history.redirects(uid(7L))), Vector(first, outgoing, high))
        assertEquals(accepted(history.redirects(uid(99L))), Vector.empty)
        assertEquals(
          accepted(history.counts(Set(merge(1L), merge(2L), merge(3L)))),
          Map(merge(1L) -> Alias.Count(2), merge(2L) -> Alias.Count(1))
        )
        assertEquals(accepted(history.counts(Set.empty)), Map.empty)
      }
    test(s"${twin.toString}: history joins owner writes and observes rollback"):
      fixture(twin) { (writer, history, scope) =>
        val value = alias(retired = 1L, current = 7L, Some(merge(1L)))
        val refused: Either[Problems, Unit] = Left(NonEmptyVector.one(Origin.Problem.Unset))
        val result = scope.atomically {
          for
            _ <- writer.redirect(value)
            found <- history.redirects(uid(7L))
            _ = assertEquals(found, Vector(value))
            counts <- history.counts(Set(merge(1L)))
            _ = assertEquals(counts, Map(merge(1L) -> Alias.Count(1)))
            _ <- refused
          yield ()
        }
        assertEquals(result, refused)
        assertEquals(accepted(history.redirects(uid(7L))), Vector.empty)
        assertEquals(accepted(history.counts(Set(merge(1L)))), Map.empty)
      }
  }

  private object SeedJson extends Newtype[String, Pure]
