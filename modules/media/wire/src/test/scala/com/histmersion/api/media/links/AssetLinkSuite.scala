package com.histmersion
package api.media.links

import api.kernel.creator.Creation
import api.media.assets.Asset

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import munit.FunSuite

final class AssetLinkSuite extends FunSuite:
  private def asked: String =
    """{"citekey":"source2001_x","assetName":"figure.png","relation":"depicts","targetType":"place","targetId":"unknown_place"}"""

  test("every adopted relation and target kind round trips without losing optional annotation fields"):
    AssetLink.Relation.values.foreach { relation =>
      AssetLink.Kind.values.foreach { kind =>
        val link = AssetLink(
          AssetLink.Id(17L),
          Asset.Source("source2001_x"),
          Asset.Name("figure.png"),
          relation,
          kind,
          AssetLink.Key("unknown_target"),
          Some(AssetLink.Region("0,0,1,1")),
          Some(AssetLink.Notes("Synthetic annotation"))
        )
        assertEquals(readFromString[AssetLink](writeToString(link)), link)
      }
    }
    val empty = AssetLink.Page.of(Vector.empty)
    assertEquals(readFromString[AssetLink.Page](writeToString(empty)), empty)
    assertEquals(
      writeToString(AssetLink.Deleted(AssetLink.Id(17L), AssetLink.Deleted.Value(literal = true))),
      """{"id":17,"deleted":true}"""
    )

  test("strict creates retain omitted optional fields and requested attribution on both wire twins"):
    val simple = readFromString[AssetLink.Create](asked)
    assertEquals(simple.xywh, None)
    assertEquals(simple.notes, None)
    assertEquals(simple.createdBy, None)
    assertEquals(simple.via, None)
    assertEquals(readFromString[AssetLink.Create](writeToString(simple)), simple)
    val attributed = asked.dropRight(1) + ""","createdBy":{"plugin":"fixture","workflow":"read"},"via":"cli"}"""
    val named = readFromString[AssetLink.Create](attributed)
    assertEquals(
      named.createdBy,
      Some(Creation.By(Some(Creation.Plugin("fixture")), Some(Creation.Workflow("read")), None, None, None))
    )
    assertEquals(named.via, Some(Creation.Via.Cli))
    assertEquals(readFromString[AssetLink.Create](writeToString(named)), named)

  test("unknown vocabulary, unknown fields and incomplete required inputs are refused by the strict codec"):
    Vector(
      asked.replace("depicts", "unknown"),
      asked.replace("place\"", "unknown\""),
      asked.dropRight(1) + ""","unexpected":true}""",
      asked.dropRight(1) + ""","createdBy":{"unexpected":true}}""",
      """{"citekey":"source2001_x"}"""
    ).foreach(document => intercept[JsonReaderException](readFromString[AssetLink.Create](document)))
