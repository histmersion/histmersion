package com.histmersion.api.kernel.operation

import Fixture.*

object Samples:
  val fixed = Operation(
    id = "fixed",
    summary = "fixed",
    surfaces = 1,
    exchange = Exchange.get(Input.empty.at("api", "things"), Output.body(Operation.json[String]))
  )
  val captured = Operation(
    id = "captured",
    summary = "captured",
    surfaces = 1,
    exchange = Exchange.get(
      Input.pair(
        Input.capture(path[String]("id")).at("api", "things").followedBy("names"),
        Input.query(query[Option[Int]]("limit").description("how many").default(10))
      ),
      Output.body(stringBody)
    )
  )
  val posted = Operation(
    id = "posted",
    summary = "posted",
    surfaces = 1,
    exchange = Exchange.post(Input.body(Operation.json[String]).at("api", "things"), Output.empty)
  )
  val empty =
    Operation(id = "empty", summary = "empty", surfaces = 1, exchange = Exchange.delete(Input.empty, Output.empty))
  val six = Operation(
    id = "six",
    summary = "six",
    surfaces = 1,
    exchange = Exchange.get(
      Input
        .sextuple(
          Input.query(query[Int]("a")),
          Input.query(query[Int]("b")),
          Input.query(query[Int]("c")),
          Input.query(query[Int]("d")),
          Input.query(query[Int]("e")),
          Input.query(query[Int]("f"))
        )
        .at("api", "geo"),
      Output.body(stringBody)
    )
  )
  val tile = Operation(
    id = "tile",
    summary = "tile",
    surfaces = 1,
    exchange = Exchange.get(
      Input.quadruple(
        Input.capture(path[String]("layer")).at("api", "tiles"),
        Input.capture(path[Int]("z")),
        Input.capture(path[Int]("x")),
        Input.capture(path[Int]("y"))
      ),
      Output.quintuple(
        Output.bytes,
        Output.header(header[String]("Content-Type")),
        Output.header(header[Option[String]]("Content-Encoding")),
        Output.header(header[String]("Cache-Control")),
        Output.status
      )
    )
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
    exchange = Exchange.get(Input.query(kindQuery).at("api", "reading"), Output.body(Operation.json[String]))
  )
  val replacement = Operation(
    id = "replace",
    summary = "replace",
    surfaces = 1,
    exchange = Exchange.put(
      Input.pair(Input.capture(path[String]("citekey")).at("api", "sources"), Input.body(Operation.json[String])),
      Output.body(text)
    )
  )
