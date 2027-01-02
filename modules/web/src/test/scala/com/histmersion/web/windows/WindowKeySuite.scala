package com.histmersion
package web.windows

import api.automation.goals.Goal
import api.automation.managers.ManagerInfo
import api.library.Citekey
import api.library.acquisition.Worklist
import api.research.articles.Slug
import kernel.boundary.dom.DomValue

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class WindowKeySuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private val plain: Vector[WindowKey] = Vector(
    WindowKey.Jobs,
    WindowKey.Upload,
    WindowKey.Acquire,
    WindowKey.Tasks,
    WindowKey.Log,
    WindowKey.ApiKey,
    WindowKey.About,
    WindowKey.Runs,
    WindowKey.Models,
    WindowKey.Approvals,
    WindowKey.Goals,
    WindowKey.GoalBoard,
    WindowKey.Merge,
    WindowKey.Managers
  )

  private val subject: Gen[String] =
    Gen.nonEmptyListOf(Gen.oneOf(Gen.alphaNumChar.map(_.toString), Gen.oneOf("_", "-", ".", ":", "é"))).map(_.mkString)

  private def made[T](text: String)(using dom: DomValue[T]): T =
    dom.read(text).fold(refusal => throw IllegalArgumentException(refusal.toString), identity)

  private val keyed: Gen[WindowKey] =
    for
      text <- subject
      key <- Gen.oneOf(
        WindowKey.Source(made[Citekey](text)),
        WindowKey.Article(made[Slug](text)),
        WindowKey.Graph(made[Citekey](text)),
        WindowKey.EditSource(made[Citekey](text)),
        WindowKey.GoalPage(made[Goal.Slug](text))
      )
    yield key

  test("an upload for an acquisition item reads back with its item"):
    holds(Prop.forAll(Gen.choose(1, 1000000)) { number =>
      val key = WindowKey.UploadFor(made[Worklist.Id](number.toString))
      WindowKey.parse(key.wire) == Some(key) && key.wire == s"upload:$number"
    })

  test("every window's wire form reads back as the window"):
    plain.foreach(key => assertEquals(WindowKey.parse(key.wire), Some(key), key.wire))
    holds(Prop.forAll(keyed)(key => WindowKey.parse(key.wire) == Some(key)))

  test("the wire forms are the earlier page's, so its links reopen the same windows"):
    assertEquals(
      plain.map(_.wire),
      Vector(
        "jobs",
        "upload",
        "acquire",
        "tasks",
        "log",
        "key",
        "about",
        "runs",
        "models",
        "approvals",
        "goals",
        "goal-board",
        "merge",
        "managers"
      )
    )
    assertEquals(WindowKey.Source(Citekey("smith2001")).wire, "source:smith2001")
    assertEquals(WindowKey.Article(Slug("bronze-age")).wire, "article:bronze-age")
    assertEquals(WindowKey.Graph(Citekey("smith2001")).wire, "graph:smith2001")
    assertEquals(WindowKey.EditSource(Citekey("smith2001")).wire, "edit:smith2001")
    assertEquals(WindowKey.GoalPage(Goal.Slug("aegean")).wire, "goal:aegean")

  test("an unknown entry or a window without its subject opens nothing"):
    Vector("", "source:", "goal", "nothing", "run:12", "run:", "manager:", "jobs:1").foreach(raw =>
      assertEquals(WindowKey.parse(raw), None, raw)
    )
    assertEquals(WindowKey.parse("manager:review"), Some(WindowKey.Manager(ManagerInfo.Id("review"))))
    assertEquals(WindowKey.parse("  about "), Some(WindowKey.About))

  test("every window has a sentence-case title"):
    (plain :+ WindowKey.Source(Citekey("a"))).foreach(key => assert(key.title.headOption.exists(_.isUpper), key.wire))
