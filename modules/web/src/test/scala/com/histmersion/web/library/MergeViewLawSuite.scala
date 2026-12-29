package com.histmersion
package web.library

import api.data.exchange.Merge
import api.kernel.time.Year

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import munit.FunSuite

final class MergeViewLawSuite extends FunSuite:
  private def issue(id: String, severity: String, decision: Option[String], condition: Boolean): Merge.Issue =
    readFromString[Merge.Issue](
      s"""{"id":"$id","kind":"status-differs","severity":"$severity","entity":"source","title":"t $id",
          "left":{"uid":"00000000-0000-0000-0000-000000000005","label":"smith2001","lines":[]},
          "right":{"uid":"00000000-0000-0000-0000-000000000006","label":"smith2001a","lines":[]},
          "why":[],"options":["keep-left","keep-right","rename-right"],"suggested":null,
          "condition":${if condition then """{"issue":"other","when":"both"}""" else "null"},
          "decision":${decision.fold("null")(d => s"\"$d\"")},"decidedBy":null,"detail":null}"""
    )

  private val open = issue(id = "a", severity = "blocking", decision = None, condition = false)
  private val decided = issue(id = "b", severity = "blocking", decision = Some("keep-left"), condition = false)
  private val conditional = issue(id = "c", severity = "blocking", decision = None, condition = true)
  private val defaulted = issue(id = "d", severity = "default", decision = Some("keep-right"), condition = false)
  private val information = issue(id = "e", severity = "info", decision = None, condition = false)

  private def field(name: String, here: Option[String], bundle: Option[String]): Merge.Issue.Field =
    Merge.Issue.Field(
      field = MyLibrary.present[Merge.Text](name).get,
      left = here.flatMap(MyLibrary.present[Merge.Text]),
      right = bundle.flatMap(MyLibrary.present[Merge.Text])
    )

  test("issues are grouped in master's order and empty groups are left out"):
    assertEquals(
      MergeView
        .grouped(Vector(information, defaulted, conditional, decided, open))
        .map(section => section.group -> section.issues.map(_.id)),
      Vector(
        MergeView.Group.Open -> Vector(open.id),
        MergeView.Group.Decided -> Vector(decided.id),
        MergeView.Group.Conditional -> Vector(conditional.id),
        MergeView.Group.Defaults -> Vector(defaulted.id),
        MergeView.Group.Info -> Vector(information.id)
      )
    )

  test("the filter matches the id, the kind, the title and either side's label"):
    val all = Vector(open, decided)
    assertEquals(MergeView.filtered(all, "STATUS").size, 2)
    assertEquals(MergeView.filtered(all, "t b").map(_.id), Vector(decided.id))
    assertEquals(MergeView.filtered(all, "smith2001a").size, 2)
    assertEquals(MergeView.filtered(all, "  ").size, 2)
    assertEquals(MergeView.filtered(all, "nothing like it"), Vector.empty)

  test("a choice with an argument round-trips through its wire text"):
    val renamed = MergeView.Choice(Merge.Issue.Alternative.RenameRight, Some("smith2001b"))
    assertEquals(MergeView.Choice.written(renamed), Merge.Text("rename-right:smith2001b"))
    assertEquals(MergeView.Choice.of(MergeView.Choice.written(renamed)), Some(renamed))
    Merge.Issue.Alternative.values.foreach { alternative =>
      val plain = MergeView.Choice(alternative, None)
      assertEquals(MergeView.Choice.of(MergeView.Choice.written(plain)), Some(plain))
    }
    assertEquals(MergeView.Choice.of(Merge.Text("nonsense")), None)

  test("a decision replaces only its own issue, a taken-back one disappears, and only file keeps its text"):
    val first = MergeView.decide(
      MergeView.empty,
      Merge.Issue.Id("b"),
      Some(MergeView.Choice(Merge.Issue.Alternative.KeepLeft, None)),
      Some(Merge.Text("ignored"))
    )
    val second = MergeView.decide(
      first,
      Merge.Issue.Id("a"),
      Some(MergeView.Choice(Merge.Issue.Alternative.File, Some("merged/x.md"))),
      Some(Merge.Text("merged"))
    )
    assertEquals(second.resolve.map(_.issue), Vector(Merge.Issue.Id("a"), Merge.Issue.Id("b")))
    assertEquals(second.resolve.map(_.text), Vector(Some(Merge.Text("merged")), None))
    assertEquals(MergeView.decide(second, Merge.Issue.Id("a"), None, None).resolve, first.resolve)
    assertEquals(
      MergeView.chosen(second, Merge.Issue.Id("b")),
      Some(MergeView.Choice(Merge.Issue.Alternative.KeepLeft, None))
    )

  test("decisions read from a file win over the ones made here"):
    val here = MergeView.decide(
      MergeView.empty,
      Merge.Issue.Id("a"),
      Some(MergeView.Choice(Merge.Issue.Alternative.KeepLeft, None)),
      None
    )
    val read = MergeView.decide(
      MergeView.empty,
      Merge.Issue.Id("a"),
      Some(MergeView.Choice(Merge.Issue.Alternative.KeepRight, None)),
      None
    )
    assertEquals(
      MergeView.overridden(resolutions = here, read = read).resolve.map(_.decision),
      Vector(Merge.Text("keep-right"))
    )

  test("the result column follows the decision for the row the issue is about"):
    val status = field(name = "status", here = Some("current"), bundle = Some("contested"))
    val title = field(name = "title", here = Some("A"), bundle = Some("B"))
    assertEquals(MergeView.resultOf(open, status, None), Some(Left("to decide")))
    assertEquals(
      MergeView.resultOf(open, status, Some(MergeView.Choice(Merge.Issue.Alternative.KeepRight, None))),
      Some(Right("contested"))
    )
    assertEquals(MergeView.resultOf(open, title, None), None)

  test("rows that differ come first and empty rows are dropped"):
    val same = field(name = "year", here = Some("2001"), bundle = Some("2001"))
    val differs = field(name = "title", here = Some("A"), bundle = Some("B"))
    val empty = field(name = "doi", here = None, bundle = None)
    assertEquals(MergeView.rows(Vector(same, empty, differs)), Vector(differs -> true, same -> false))

  test("the merged text starts with conflict markers that block the decision"):
    val text = readFromString[Merge.Issue.Comparison](
      """{"base":"x","left":"a","right":"b","hunks":[
          {"conflict":false,"base":["same"],"left":["same"],"right":["same"]},
          {"conflict":true,"base":["x"],"left":["a"],"right":["b"]}]}"""
    )
    val marked = MergeView.markedText(text)
    assertEquals(
      marked,
      Vector("same", "<<<<<<< here", "a", "||||||| common version", "x", "=======", "b", ">>>>>>> bundle")
        .mkString("\n")
    )
    assert(MergeView.hasMarkers(marked))
    assert(!MergeView.hasMarkers("same\na"))

  test("spans are bars on their hull with a margin"):
    val left = Merge.Issue.Span(start = Some(Year(-1300L)), end = Some(Year(-1100L)))
    val right = Merge.Issue.Span(start = Some(Year(-1200L)), end = None)
    val (low, high) = MergeView.axis(Vector(left, right)).get
    assertEquals((low, high), (Year(-1320L), Year(-1080L)))
    val (at, width) = MergeView.bar(left, low = low, high = high)
    assertEqualsDouble(at, 100.0 * 20 / 240, 1e-9)
    assertEqualsDouble(width, 100.0 * 200 / 240, 1e-9)
    assertEquals(MergeView.axis(Vector.empty), None)
    assertEquals(MergeView.openPeriod(right), "1200 BCE–…")
