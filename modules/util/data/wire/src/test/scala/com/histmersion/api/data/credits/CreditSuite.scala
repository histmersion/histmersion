package com.histmersion
package api.data.credits

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.histmersion.kernel.boundary.text.Show.shown
import munit.FunSuite

final class CreditSuite extends FunSuite:
  private def entry: Credit = Credit(
    name = Credit.Name("Dataset"),
    usedFor = Credit.UsedFor("Physical names"),
    licence = Credit.Licence("Attribution"),
    licenceUrl = Some(Credit.Url("licence")),
    credit = Credit.Text("The contributor"),
    url = Credit.Url("source"),
    onMap = Credit.OnMap(literal = false)
  )

  test("dataset credit JSON retains its distinct values, optional link and map flag"):
    val encoded = writeToString(entry)
    assertEquals(readFromString[Credit](encoded), entry)
    assert(encoded.contains("\"onMap\":false"))

  test("dataset credit Markdown includes the source and licence links"):
    val rendered = CreditOperations.markdown(CreditOperations.List, (), Credits(Vector(entry))).shown
    assert(rendered.contains("[Dataset](source)"))
    assert(rendered.contains("[Attribution](licence)"))
    assert(rendered.contains("Physical names"))
    assert(rendered.contains("The contributor"))

  test("an empty credits table renders its absence"):
    assertEquals(Credit.markdown(Vector.empty).shown, "No dataset credits.")
