package com.histmersion
package domain.research.stored

import domain.automation.managers.Manager
import domain.automation.subjects.{OpenWork, Proposal, Subject}
import domain.research.articles.Article
import domain.research.workflows.ReviewManagerPolicy.{Churn, Count, RunMark}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class ResearchKindStatesSuite extends FunSuite:
  private def ok[A](found: Either[?, A]): A = found.fold(problems => fail(problems.toString), identity)

  private val master = Manager.Item.State(
    """{"history":[{"run":"5ff0af60-5425-4755-81ef-b41c4ea4cf5f","before":-1,"after":3,"maxReopened":1,"escalated":0,"churn":true,"pairsBefore":4,"pairsAfter":2}],"before":3,"reopened":0,"pairsBefore":null,"spec":{"title":"Kept","kind":"concept","filter":null}}"""
  )

  test("master's review marks read, churn as a boolean and explicit nulls as absent"):
    val marks = ok(ReviewStates.marks(master))
    assertEquals(
      marks.history.map(mark => (mark.run, mark.after, mark.churn, mark.pairsAfter)),
      Vector((RunMark.Run("5ff0af60-5425-4755-81ef-b41c4ea4cf5f"), Count(3), Churn.Churn, Some(Count(2))))
    )
    assertEquals((marks.before, marks.pairsBefore, marks.reopened), (Some(Count(3)), None, Count(0)))

  test("writing the marks keeps every key another kind claims and reads back the same marks"):
    val marks = ok(ReviewStates.marks(master))
    val changed = marks.modify(_.filterHits).setTo(Some(Count(7))).modify(_.before).setTo(None)
    val written = ReviewStates.written(changed, master)
    assertEquals(ok(ReviewStates.marks(written)), changed)
    assertEquals(CompileSpecs.spec(written).map(_.title), Some(Article.Title("Kept")))
    assertEquals(ReviewStates.written(ok(ReviewStates.marks(written)), written), written)

  test("an unreadable state is a named stored-data problem"):
    assert(ReviewStates.marks(Manager.Item.State("""{"history":"no"}""")).isLeft)

  test("an approved plan's article becomes a compile spec that reads back its title, kind and filter"):
    val article = Proposal.Article(
      slug = Subject("zq-harbours"),
      title = OpenWork.Text("Harbours of Ostia"),
      kind = OpenWork.Text("concept"),
      filter = Proposal.Selection(
        query = Some(OpenWork.Text("harbour")),
        topics = Vector.empty,
        tags = Vector(OpenWork.Text("ports")),
        status = Vector.empty,
        places = Vector.empty,
        authors = Vector.empty,
        from = None,
        to = None,
        extraQueries = Vector.empty
      ),
      why = OpenWork.Text("It compares the harbours."),
      hits = OpenWork.Number(6),
      overlap = Proposal.Ratio(0.1),
      overlapWith = None
    )
    val spec = CompileSpecs.spec(CompileSpecs.planned(article)).getOrElse(fail("unreadable spec"))
    assertEquals(spec.title, Article.Title("Harbours of Ostia"))
    assertEquals(spec.kind, Some(Article.Kind.Word("concept")))
    assertEquals(spec.filter.flatMap(_.query), Some(Article.Filter.Query("harbour")))
    assertEquals(spec.filter.map(_.tags), Some(Vector(Article.Tag("ports"))))
