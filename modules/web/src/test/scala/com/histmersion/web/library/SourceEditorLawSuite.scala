package com.histmersion
package web.library

import api.kernel.time.Year
import api.library.sources.{Patch, Source}
import web.widgets.ChipInput

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class SourceEditorLawSuite extends FunSuite:
  private val source: Source.Detail = readFromString[Source.Shown](
    """{"source":{"citekey":"smith2001","uid":"00000000-0000-0000-0000-000000000001",
       "title":"The book","authors":["Smith"],"doi":null,"year":null,"venue":null,"status":"current",
       "topics":[],"regions":[],"tags":["bronze age","trade"],"periodStart":null,"periodEnd":null,
       "summary":"The summary","notes":null,"provenance":null,"ocrMarkdown":null,
       "creator":{"kind":"manual","surface":"web","plugin":null,"workflow":null,"agent":null,"job":null},
       "createdAt":"2001-01-01","updatedAt":"2001-01-01T00:00:00Z","origin":"00000000-0000-0000-0000-000000000002"},
       "findings":[],"formatting":[],"illustration":null}"""
  ).source
  private val untouched: SourceEditor.Draft = SourceEditor.Draft.of(source)

  test("an untouched draft changes nothing"):
    assertEquals(SourceEditor.changes(source, untouched), Right(None))

  test("only the changed field is sent, guarded by the version the form was loaded from"):
    val patch = SourceEditor.changes(source, untouched.modify(_.venue).setTo("Antiquity")).toOption.flatten.get
    assertEquals(patch.metadata.flatMap(_.venue), Some(Some(Source.Venue("Antiquity"))))
    assertEquals(patch.metadata.flatMap(_.title), None)
    assertEquals(patch.summary, None)
    assertEquals(patch.period, None)
    assertEquals(patch.ifUpdatedAt, Some(source.updatedAt))

  test("a blank title is refused before anything is sent"):
    val refused = SourceEditor.changes(source, untouched.modify(_.title).setTo("  "))
    assertEquals(refused.left.toOption.map(_.map(_(0))), Some(Vector(SourceEditor.Field.Title)))

  test("a period is typed in BCE and CE years and sent as signed years"):
    val patch =
      SourceEditor.changes(source, untouched.modify(_.from).setTo("1300 BCE").modify(_.to).setTo("-1100")).toOption
    assertEquals(
      patch.flatten.flatMap(_.period),
      Some(Some(Patch.Span(start = Year(-1300L), end = Year(-1100L))))
    )

  test("half a period is refused"):
    val refused = SourceEditor.changes(source, untouched.modify(_.from).setTo("1300 BCE").modify(_.to).setTo(""))
    assertEquals(refused.left.toOption.map(_.map(_(0))), Some(Vector(SourceEditor.Field.Period)))

  test("tags are sent as what was added and what was removed"):
    val patch = SourceEditor.changes(source, untouched.modify(_.tags).setTo("bronze age\nshipwrecks")).toOption.flatten
    val tags = patch.flatMap(_.tags).get
    assertEquals(tags.add, Some(Vector(Source.Tag("shipwrecks"))))
    assertEquals(tags.remove, Some(Vector(Source.Tag("trade"))))
    assertEquals(tags.replace, None)

  test("a summary cannot be cleared, the patch has no way to say so"):
    val cleared = SourceEditor.changes(source, untouched.modify(_.summary).setTo(""))
    assertEquals(cleared.left.toOption.map(_.map(_(0))), Some(Vector(SourceEditor.Field.Summary)))

  test("chip entries and the draft's lines are the same list"):
    val typed = "Smith\n\n  Jones \nSmith"
    assertEquals(SourceEditor.entries(typed).map(ChipInput.written(_)), Vector("Smith", "Jones", "Smith"))
    assertEquals(SourceEditor.joined(SourceEditor.entries(typed)), "Smith\nJones\nSmith")
    assertEquals(SourceEditor.entries(""), Vector.empty)

  test("the typed year is echoed in era form"):
    assertEquals(SourceEditor.echo("-1300"), "= 1300 BCE")
    assertEquals(SourceEditor.echo("530"), "= 530 CE")
    assertEquals(SourceEditor.echo(""), "")
    assertEquals(SourceEditor.echo("soon"), "not a year")
