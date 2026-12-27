package com.histmersion
package domain.automation.managers

import domain.automation.subjects.Goal
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.creator.Creator
import kernel.Newtype
import util.database.SharedMemory

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.nio.charset.StandardCharsets
import java.time.{Clock, Instant, ZoneOffset}

final class ManagerIdOrderLawSuite extends FunSuite:
  import ManagerIdOrderLawSuite.Named

  private given Creator = Creator.unrecorded

  private def bytes(text: String): Vector[Int] = text.getBytes(StandardCharsets.UTF_8).toVector.map(_ & 0xff)

  private def byteOrder(left: String, right: String): Int =
    val (a, b) = (bytes(left), bytes(right))
    a.zip(b).find(_ != _).fold(Integer.compare(a.length, b.length))((x, y) => Integer.compare(x, y))

  test("L3: manager ids order as PostgreSQL's COLLATE \"C\" does: by UTF-8 bytes, supplementary characters included"):
    val text = Gen
      .listOf(
        Gen.oneOf(Gen.const("a"), Gen.const("Z"), Gen.const(""), Gen.const("�"), Gen.const("😀"), Gen.const("é"))
      )
      .map(_.mkString)
    val property = Prop.forAll(text, text) { (left, right) =>
      Integer.signum(Manager.Id.collated.compare(Named.id(left), Named.id(right))) == Integer.signum(
        byteOrder(left = left, right = right)
      )
    }
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(1_000), property)
    assert(result.passed, result.status.toString)

  test("L3: the in-memory manager list uses that order, not UTF-16's"):
    val clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)
    val managers = ManagerService.InMemory(SharedMemory().cell(ManagerState.empty), _ => Right(false), clock)
    val names = Vector("😀", "�", "a")
    names.foreach { name =>
      val _ = managers.create(
        ManagerService.Created(
          Named.id(name),
          ManagerKindDefinition.Kind("scripted"),
          Option.empty[Goal.Slug],
          Manager.State.Paused,
          Manager.PauseRuns(literal = false),
          Manager.Config.empty,
          None,
          None
        )
      )
    }
    assertEquals(
      managers.listed.map(_.map(_.id)),
      Right(Vector(Named.id("a"), Named.id("�"), Named.id("😀")))
    )

object ManagerIdOrderLawSuite:
  object Named extends Newtype[String, Pure]:
    def id(raw: String): Manager.Id = Manager.Id.lift.carried(carry(raw))
