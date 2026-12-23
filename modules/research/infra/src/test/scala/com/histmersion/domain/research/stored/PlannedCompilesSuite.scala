package com.histmersion
package domain.research.stored

import domain.automation.managers.{Manager, ManagerService, ManagerState}
import domain.automation.subjects.Goal
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.creator.Creator
import domain.research.articles.Article
import domain.research.workflows.PlannedCompiles
import kernel.Newtype
import util.database.SharedMemory

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class PlannedCompilesSuite extends FunSuite:
  import PlannedCompilesSuite.*

  private given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Cli))

  private def ok[A](found: Either[?, A]): A = found.fold(problems => fail(problems.toString), identity)

  test("a compile item's stored spec reads its title and filter; another kind's state reads as none"):
    assertEquals(
      CompileSpecs.read(
        Raw.state(
          """{"spec":{"title":"Walls of Rome","kind":"concept","filter":{"query":"walls","topics":["rome"],"tags":[],"status":[],"places":[],"authors":[],"extraQueries":[]}},"history":[]}"""
        )
      ),
      Some(
        PlannedCompiles.Spec(
          Article.Title("Walls of Rome"),
          Some(
            Article.Filter(
              Some(Article.Filter.Query("walls")),
              Vector(Article.Filter.Topic("rome")),
              Vector.empty,
              Vector.empty,
              Vector.empty,
              Vector.empty,
              from = None,
              to = None,
              extraQueries = Vector.empty
            )
          )
        )
      )
    )
    assertEquals(CompileSpecs.read(Raw.state("""{"oa":{"doi":"10.1/x"}}""")), None)
    assertEquals(CompileSpecs.read(Raw.state("not json")), None)

  test("the articles a seeding manager planned count toward its area: open or done compiles, once each"):
    val managers = ManagerService.InMemory(SharedMemory().cell(ManagerState.empty), clock)
    val _ = ok(
      managers.create(
        ManagerService.Created(
          Manager.Id("seed:rome"),
          PlannedCompiles.seed,
          Some(Goal.Slug("rome")),
          Manager.State.Active,
          Manager.PauseRuns(literal = false),
          Manager.Config.empty,
          None,
          None
        )
      )
    )
    def compile(target: String, title: String): Manager.Item =
      ok(
        managers.add(
          Manager.Item.Added(
            Manager.Item.Key(Manager.Id("seed:rome"), PlannedCompiles.compile, Raw.target(target)),
            Manager.Item.Priority(0),
            None,
            Raw.state(s"""{"spec":{"title":"$title"}}"""),
            Manager.Item.Origin.Chain
          )
        )
      )
    val _ = compile(target = "walls", title = "Walls")
    val gates = compile(target = "gates", title = "Gates")
    val _ = ok(
      managers.add(
        Manager.Item.Added(
          Manager.Item.Key(Manager.Id("seed:rome"), ManagerKindDefinition.Item("propose-articles"), Raw.target("rome")),
          Manager.Item.Priority(0),
          None,
          Manager.Item.State.empty,
          Manager.Item.Origin.Person
        )
      )
    )
    val _ = ok(
      managers.transition(
        gates.id,
        Manager.Item.Status.Pending,
        Manager.Item.Change.of(gates).modify(_.status).setTo(Manager.Item.Status.Cancelled),
        Manager.Item.Status.Move.Proceed
      )
    )
    val planned = ok(PlannedCompiles(managers, CompileSpecs).planned(Vector(Goal.Slug("rome"), Goal.Slug("ostia"))))
    assertEquals(planned.map(found => (found.slug.toString, found.title)), Vector("walls" -> Article.Title("Walls")))

object PlannedCompilesSuite:
  def clock: Clock = Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC)

  object Raw extends Newtype[String, Pure]:
    def state(raw: String): Manager.Item.State = Manager.Item.State.lift.carried(carry(raw))
    def target(raw: String): Manager.Item.Target = Manager.Item.Target.lift.carried(carry(raw))
