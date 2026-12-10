package com.histmersion.api.kernel.operation

import Fixture.*

object Samples:
  val fixed = Operation(
    id = "fixed",
    summary = "fixed",
    surfaces = 1,
    endpoint = Operation.answering.get.in("api" / "things").out(Operation.json[String])
  )
  val captured = Operation(
    id = "captured",
    summary = "captured",
    surfaces = 1,
    endpoint = Operation.answering.get
      .in("api" / "things" / path[String]("id") / "names")
      .in(query[Option[Int]]("limit").description("how many").default(10))
      .out(stringBody)
  )
  val posted = Operation(
    id = "posted",
    summary = "posted",
    surfaces = 1,
    endpoint = Operation.answering.post.in("api" / "things").in(Operation.json[String])
  )
  val empty = Operation(id = "empty", summary = "empty", surfaces = 1, endpoint = Operation.answering.delete)
  val six = Operation(
    id = "six",
    summary = "six",
    surfaces = 1,
    endpoint = Operation.answering.get
      .in("api" / "geo")
      .in(query[Int]("a"))
      .in(query[Int]("b"))
      .in(query[Int]("c"))
      .in(query[Int]("d"))
      .in(query[Int]("e"))
      .in(query[Int]("f"))
      .out(stringBody)
  )
  val tile = Operation(
    id = "tile",
    summary = "tile",
    surfaces = 1,
    endpoint = Operation.answering.get
      .in("api" / "tiles" / path[String]("layer") / path[Int]("z") / path[Int]("x") / path[Int]("y"))
      .out(byteArrayBody)
      .out(header[String]("Content-Type"))
      .out(header[Option[String]]("Content-Encoding"))
      .out(header[String]("Cache-Control"))
      .out(statusCode)
  )
  val migrated = Operation(
    id = "migrated",
    summary = "migrated",
    surfaces = 1,
    exchange = Exchange.get(Input.empty.at("api"), Output.empty)
  )
  val literal = "Operation(endpoint = Operation.answering.get)"
  val filtered = Operation(
    id = "filtered",
    summary = "filtered",
    surfaces = 1,
    endpoint = Operation.answering.get.in("api" / "reading").in(kindQuery).out(Operation.json[String])
  )
  val replacement = Operation(
    id = "replace",
    summary = "replace",
    surfaces = 1,
    endpoint =
      Operation.answering.put.in("api" / "sources" / path[String]("citekey")).in(Operation.json[String]).out(text)
  )
