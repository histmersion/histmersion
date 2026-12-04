package com.histmersion.api.settings

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import munit.FunSuite

final class FieldWireSuite extends FunSuite:
  private val port = Field(
    key = Field.Key("histmersion.server.port"),
    section = Field.Section("server"),
    kind = Field.Kind.Number,
    doc = Field.Doc(""),
    default = Some(Field.Value("8000")),
    value = None,
    effective = Some(Field.Value("8000")),
    source = Field.Source.Default,
    envVar = Some(Field.Variable("HISTMERSION_PORT")),
    restart = Some(Field.Restart("the listener is bound once")),
    credential = Some(Field.Credential(Field.Credential.Rule.FromEnvironment, Field.Credential.Form.Unset, None)),
    locked = None,
    resolved = None
  )

  private val written =
    """{"key":"histmersion.server.port","section":"server","kind":"number","doc":"","default":"8000","value":null,""" +
      """"effective":"8000","source":"default","envVar":"HISTMERSION_PORT","restart":"the listener is bound once",""" +
      """"credential":{"rule":"environment","form":"unset","shown":null},"locked":null,"resolved":null}"""

  test("a field is written as settings.json writes it, every field stated"):
    assertEquals(writeToString(port), written)

  test("a field reads back from settings.json's spelling"):
    assertEquals(readFromString[Field](written), port)

  test("the enums are spelled as master spells them"):
    assertEquals(writeToString(Field.Kind.Items), "\"list\"")
    assertEquals(writeToString(Field.Source.Environment), "\"environment\"")
    assertEquals(writeToString(Field.Credential.Rule.Reference), "\"reference\"")
    assertEquals(writeToString(Field.Credential.Form.Literal), "\"value\"")
