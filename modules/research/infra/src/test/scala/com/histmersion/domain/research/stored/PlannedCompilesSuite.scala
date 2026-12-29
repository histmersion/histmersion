package com.histmersion
package domain.research.stored

import domain.automation.managers.{Manager, ManagerService, ManagerState}
import domain.automation.subjects.Goal
import domain.automation.workflows.{ManagerKindDefinition, ObjectiveProgress}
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

  test("master's stored compile spec reads: why and kind beside the title, explicit nulls, a reopened count"):
    def stored(query: String): Manager.Item.State =
      Raw.state(
        s"""{"spec": {"why": "It would compare the two harbours.", "kind": "concept", "title": "Harbours of Ostia", "filter": {"to": null, "from": null, "tags": ["ports"], "query": $query, "places": [], "status": [], "topics": [], "authors": [], "extraQueries": []}}, "history": [], "reopened": 0}"""
      )
    def filtered(query: Option[Article.Filter.Query]): PlannedCompiles.Spec =
      PlannedCompiles.Spec(
        Article.Title("Harbours of Ostia"),
        Some(
          Article.Filter(
            query,
            Vector.empty,
            Vector(Article.Tag("ports")),
            Vector.empty,
            Vector.empty,
            Vector.empty,
            from = None,
            to = None,
            extraQueries = Vector.empty
          )
        )
      )
    assertEquals(
      CompileSpecs.read(stored("\"\\\"harbour\\\" -Portus\"")),
      Some(filtered(Some(Article.Filter.Query("\"harbour\" -Portus"))))
    )
    assertEquals(CompileSpecs.read(stored("null")), Some(filtered(None)))

  test("the articles a seeding manager planned count toward its area: open or done compiles, once each"):
    val managers =
      ManagerService.InMemory(SharedMemory().cell(ManagerState.empty), goal => Right(goal == Goal.Slug("rome")), clock)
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
    assertEquals(
      ok(PlannedCompiles(managers, CompileSpecs).open(Set(Goal.Slug("rome"), Goal.Slug("ostia")))),
      Map(Goal.Slug("rome") -> ObjectiveProgress.Count(1), Goal.Slug("ostia") -> ObjectiveProgress.Count(0))
    )

object PlannedCompilesSuite:
  def clock: Clock = Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC)

  object Raw extends Newtype[String, Pure]:
    def state(raw: String): Manager.Item.State = Manager.Item.State.lift.carried(carry(raw))
    def target(raw: String): Manager.Item.Target = Manager.Item.Target.lift.carried(carry(raw))
