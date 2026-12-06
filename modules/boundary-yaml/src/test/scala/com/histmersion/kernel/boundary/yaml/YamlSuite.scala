package com.histmersion.kernel.boundary.yaml

import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.yaml.Yaml.{Field, Key, Mapping}
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive
import munit.FunSuite

final class YamlSuite extends FunSuite:
  import YamlSuite.*

  private def finding(claim: String, latitude: Option[Double], confidence: Option[String]): Mapping =
    Mapping(
      Vector(
        Field.of(Key("claim"), claim),
        Field.of(Key("lat"), latitude),
        Field.of(Key("period_start"), Option(-1520L)),
        Field.of(Key("tags"), Vector(Label("zq-claim"))),
        Field.of(Key("confidence"), confidence)
      )
    )

  private def front(notes: Option[Body]): Text =
    Mapping(
      Vector(
        Field.of(Key("citekey"), Label("zqalpha1990_tell")),
        Field.of(Key("doi"), Option.empty[Label]),
        Field.of(Key("authors"), Vector(Label("Zqauthor, Ann"), Label("Zqwriter, Bo"))),
        Field.of(Key("year"), Option(Count.of(1990))),
        Field.of(Key("calibre_id"), Option(Label("2712"))),
        Field.of(Key("topics"), Vector.empty[Label]),
        Field.of(Key("findings"), Vector(finding("the walls", Some(40.0), Some("high")), finding("tin", None, None)))
      )
    ).note[Text, Body, Pure](notes)

  test("a mapping keeps its fields' order, writes null, block lists, nested mappings and quotes a numeric string"):
    assertEquals(
      Text.written(front(None)),
      """---
        |citekey: zqalpha1990_tell
        |doi: null
        |authors:
        |- Zqauthor, Ann
        |- Zqwriter, Bo
        |year: 1990
        |calibre_id: '2712'
        |topics: []
        |findings:
        |- claim: the walls
        |  lat: 40.0
        |  period_start: -1520
        |  tags:
        |  - zq-claim
        |  confidence: high
        |- claim: tin
        |  lat: null
        |  period_start: -1520
        |  tags:
        |  - zq-claim
        |  confidence: null
        |---
        |""".stripMargin
    )

  test("a body follows the front matter after a blank line and ends with a newline"):
    assert(Text.written(front(Some(Body("Notes on Zqtell.")))).endsWith("confidence: null\n---\n\nNotes on Zqtell.\n"))

  test("a constrained newtype is written as its base value"):
    val written = Text.written(Mapping(Vector(Field.of(Key("n"), Count.of(7)))).note[Text, Body, Pure](None))
    assertEquals(written, "---\nn: 7\n---\n")

object YamlSuite:
  type Label = Label.T
  object Label extends Newtype[String, Pure]

  type Body = Body.T
  object Body extends Newtype[String, Pure]

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    def written(text: Text): String = unwrap(text)

  type Count = Count.T
  object Count extends Newtype[Int, Positive]:
    def of(raw: Int): Count = refine(raw).fold(refusal => throw AssertionError(refusal.toString), identity)
