package com.histmersion
package util.identity

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.database.{Instance, SharedMemory, SharedTransactor, TestDatabase}
import util.nonempty.NonEmptyVector

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.UUID

final class IdentityExchangeSuite extends FunSuite:
  private enum Twin:
    case Memory, Postgres
    def label: String = this match
      case Memory   => "memory"
      case Postgres => "postgres"

  private def withService[A](twin: Twin)(use: (IdentityExchange, SharedTransactor) => A): A = twin match
    case Twin.Memory =>
      val memory = SharedMemory()
      use(IdentityExchange.InMemory(memory.cell(IdentityExchange.State.empty)), memory)
    case Twin.Postgres =>
      TestDatabase.scratch("m8_identity_exchange", collation = TestDatabase.Collation.Linguistic) { settings =>
        TestDatabase.opened(settings, Instance.Holder("identity-exchange")) { database =>
          val _ = database.migrate().fold(problems => fail(problems.toString), identity)
          use(IdentityExchange(database.transactor, PostgresIdentityExchange()), database.transactor)
        }
      }

  private def uid(ordinal: Long): Id[Record] = Id.of[Record](UUID(0L, ordinal))
  private def early: Record.Time = Record.Time.of(Clock.fixed(Instant.parse("2026-01-02T03:04:05Z"), ZoneOffset.UTC))
  private def later: Record.Time = Record.Time.of(Clock.fixed(Instant.parse("2026-01-02T03:04:06Z"), ZoneOffset.UTC))
  private def origin: Id[Origin] = Id.of[Origin](UUID(1L, 1L))
  private def kind: Record.Kind = Record.Kind("goal")
  private given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Internal))

  Twin.values.foreach { twin =>
    test(s"${twin.label}: identity clocks, redirects and rollback retain existing records") {
      withService(twin) { (service, shared) =>
        val one = Tombstone(uid(1L), kind, origin, early)
        val two = Tombstone(uid(2L), kind, origin, later)
        assertEquals(service.bury(two), Right(()))
        assertEquals(service.bury(one), Right(()))
        val redirect = Alias(retired = uid(3L), current = uid(4L), kind, None, early)
        assertEquals(service.redirect(redirect), Right(()))
        assertEquals(service.redirect(redirect), Right(()))
        assertEquals(
          service.redirect(Alias(retired = uid(3L), current = uid(3L), kind, None, early)),
          Left(NonEmptyVector.one(IdentityExchange.Refused.SelfRedirect))
        )
        val names = Vector(Alias.Name("𐐀"), Alias.Name("\uE000"), Alias.Name("é"), Alias.Name("Z"), Alias.Name("!"))
        val removed = names.map(name => Alias.Removed(name, uid(4L), origin, early))
        removed.foreach(value => assertEquals(service.removeAlias(value), Right(())))
        val before = service.snapshot(None).toOption.get
        assertEquals(before.tombstones, Vector(one, two))
        assertEquals(before.redirects, Vector(redirect))
        assertEquals(before.removed.map(_.name), names.reverse)
        assertEquals(service.snapshot(Some(early)).map(_.tombstones), Right(Vector(two)))
        assertEquals(service.snapshot(Some(early)).map(_.removed), Right(Vector.empty))
        val changed = Alias.Removed(Alias.Name("!"), uid(4L), origin, later)
        assertEquals(service.removeAlias(changed), Right(()))
        assertEquals(service.snapshot(Some(early)).map(_.removed), Right(Vector(changed)))
        assertEquals(service.reviveAlias(Alias.Name("!")), Right(()))
        assertEquals(service.snapshot(Some(early)).map(_.removed), Right(Vector.empty))
        val checkpoint = service.snapshot(None)
        val failure: Either[Problems, Unit] = Left(NonEmptyVector.one(Origin.Problem.Unset))
        assertEquals(
          shared.atomically {
            for
              _ <- service.revive(uid(1L))
              _ <- service.redirect(Alias(retired = uid(5L), current = uid(4L), kind, None, later))
              _ <- failure
            yield ()
          },
          failure
        )
        assertEquals(service.snapshot(None), checkpoint)
        assertEquals(shared.atomically(service.revive(uid(1L))), Right(()))
        assertEquals(service.snapshot(None).map(_.tombstones), Right(Vector(two)))
      }
    }
  }
