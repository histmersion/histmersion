package com.histmersion
package server

import domain.media.assets.Bytes
import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8

import scala.io.Source

final class BuiltinMediaFixtureSuite extends FunSuite:
  test("builtin metadata inputs retain every recorded master's fixture digest"):
    val source = Source.fromResource("oracle/media/builtin-provenance.json")
    val provenance = try readFromString[Json](source.mkString)
    finally source.close()
    val hashes = provenance.asObject.flatMap(_("sha256")).flatMap(_.asObject).getOrElse(fail("no fixture provenance"))
    val inputs = BuiltinMediaFixture.inputs
    val compared = hashes.fields.filter(_._1 != "traffic")
    assertEquals(compared.size, 18)
    compared.foreach { (name, expected) =>
      assertEquals(Some(Bytes.sha256(Bytes.from(inputs(name).getBytes(UTF_8).toVector)).shown), expected.asString, name)
    }
