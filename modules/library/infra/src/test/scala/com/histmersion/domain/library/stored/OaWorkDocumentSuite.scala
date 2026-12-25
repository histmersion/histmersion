package com.histmersion
package domain.library.stored

import domain.automation.managers.Manager
import domain.automation.subjects.Goal
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.library.acquisition.{Work, Worklist}
import domain.library.managers.IngestBacklog
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class OaWorkDocumentSuite extends FunSuite:
  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private def master: Manager.Item.State = Manager.Item.State(
    """{"oa":{"doi":"10.5555/zq.walls","title":"Walls of a synthetic city","year":1998,"authors":["A. Zq","B. Zq"],"venue":"Journal of Zq","goals":["zq-walls","zq-tin"],"why":"dates the walls","foundBy":"0190a2b4-0000-7000-8000-000000000001","acquireText":"A. Zq et al. (1998). Walls of a synthetic city. https://doi.org/10.5555/zq.walls (open access) — for goal zq-walls"},"history":[],"reopened":0}"""
  )

  test("master's oa-ingest state reads as the parked work, every field kept"):
    val parked = ok(OaWorkDocument.read(master))
    assertEquals(parked.doi, Work.Doi("10.5555/zq.walls"))
    assertEquals(parked.year, Some(Year(1998L)))
    assertEquals(parked.authors, Vector(Work.Author("A. Zq"), Work.Author("B. Zq")))
    assertEquals(parked.venue, Some(Work.Venue("Journal of Zq")))
    assertEquals(parked.goals, Vector(Goal.Slug("zq-walls"), Goal.Slug("zq-tin")))
    assertEquals(parked.why, IngestBacklog.Why("dates the walls"))
    assertEquals(parked.foundBy, Some(IngestBacklog.FoundBy("0190a2b4-0000-7000-8000-000000000001")))
    assert(parked.acquireText.nonEmpty)

  test("a written state keeps the item's other keys and reads back as written; null year and venue read as none"):
    val parked = ok(OaWorkDocument.read(master))
    val rewritten = OaWorkDocument.written(master, parked)
    assertEquals(ok(OaWorkDocument.read(rewritten)), parked)
    assert(OaWorkDocumentSuite.Texts.of(rewritten).contains("\"reopened\":0"), OaWorkDocumentSuite.Texts.of(rewritten))
    val sparse = Manager.Item.State(
      """{"oa":{"doi":"10.5555/zq.tin","title":"","year":null,"authors":[],"venue":null,"goals":[],"why":"","foundBy":null,"acquireText":null}}"""
    )
    val read = ok(OaWorkDocument.read(sparse))
    assertEquals(
      (read.year, read.venue, read.foundBy, read.acquireText),
      (None, None, None, Option.empty[Worklist.Text])
    )

  test("a state with no oa key, or not an object, is unreadable"):
    assert(OaWorkDocument.read(Manager.Item.State("{}")).isLeft)
    assert(OaWorkDocument.read(Manager.Item.State("[1]")).isLeft)

object OaWorkDocumentSuite:
  object Texts extends Newtype[String, Pure]:
    def of(state: Manager.Item.State): String = unwrap(lift.carried(state))
