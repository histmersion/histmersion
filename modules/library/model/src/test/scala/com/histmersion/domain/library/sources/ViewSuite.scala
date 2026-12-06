package com.histmersion.domain.library.sources

import munit.FunSuite

final class ViewSuite extends FunSuite:
  private def asked(section: Option[View.Section], scope: View.Scope, read: Body.Asked): View.Part =
    View.planned(View.Asked(section = section, scope = scope, read = read))

  private def nothing: Body.Asked = Body.Asked(heading = None, from = None, size = None)
  private def from: Body.Asked = Body.Asked(heading = None, from = Some(Body.Offset(5)), size = None)
  private def size: Body.Asked = Body.Asked(heading = None, from = None, size = Some(Body.Length(30)))
  private def heading: Body.Asked = Body.Asked(heading = Some(Body.Heading("Zqtell")), from = None, size = None)

  test("no section is the record; full text adds the scan, or a slice when an offset or a size is asked"):
    assertEquals(asked(None, View.Scope.Record, from), View.Part.Whole(View.Tail.Bare))
    assertEquals(asked(None, View.Scope.FullText, nothing), View.Part.Whole(View.Tail.Scan))
    assertEquals(asked(None, View.Scope.FullText, heading), View.Part.Whole(View.Tail.Scan))
    assertEquals(asked(None, View.Scope.FullText, from), View.Part.Whole(View.Tail.Sliced))
    assertEquals(asked(None, View.Scope.FullText, size), View.Part.Whole(View.Tail.Sliced))

  test("all is the record too, an offset or a heading asking for the full text on its own, as master's did"):
    val all = Some(View.Section.All)
    assertEquals(asked(all, View.Scope.Record, nothing), View.Part.Whole(View.Tail.Bare))
    assertEquals(asked(all, View.Scope.Record, size), View.Part.Whole(View.Tail.Bare))
    assertEquals(asked(all, View.Scope.Record, from), View.Part.Whole(View.Tail.Sliced))
    assertEquals(asked(all, View.Scope.Record, heading), View.Part.Whole(View.Tail.Scan))
    assertEquals(asked(all, View.Scope.FullText, size), View.Part.Whole(View.Tail.Sliced))

  test("every other section is its part alone, whatever else is asked"):
    val parts = Vector(
      View.Section.Summary -> View.Part.Summary,
      View.Section.Findings -> View.Part.Findings,
      View.Section.Notes -> View.Part.Notes,
      View.Section.Toc -> View.Part.Toc,
      View.Section.Body -> View.Part.Text
    )
    parts.foreach((section, part) => assertEquals(asked(Some(section), View.Scope.FullText, from), part))
