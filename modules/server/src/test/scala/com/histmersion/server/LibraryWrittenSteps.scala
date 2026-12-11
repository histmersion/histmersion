package com.histmersion
package server

object LibraryWrittenSteps:
  final case class Request(method: String, path: String, body: String)

  private def put(path: String, body: String): Request = Request(method = "PUT", path = path, body = body)

  def request(step: String): Option[Request] = step match
    case "put alpha (an edge to a source not stored yet, to an article, to a work)" =>
      Some(put(path = "/api/sources/zqalpha1990_tell", body = alpha))
    case "put beta (promotes the parked edge)" => Some(put(path = "/api/sources/zqbeta2001_cove", body = beta))
    case "put gamma (a short form of alpha's challenge)" =>
      Some(put(path = "/api/sources/zqgamma1975_kings", body = gamma))
    case "put delta (to be deleted)"         => Some(put(path = "/api/sources/zqdelta2010_gone", body = delta))
    case "put epsilon (cited by an article)" => Some(put(path = "/api/sources/zqeps1999_cited", body = epsilon))
    case "put refused: a bad citekey"        => Some(put(path = "/api/sources/Bad%20Key", body = """{"title":"x"}"""))
    case "put refused: an unknown key"       =>
      Some(put(path = "/api/sources/zqx2000_x", body = """{"title":"x","nope":1}"""))
    case "put refused: an edge from another source" =>
      Some(
        put(
          path = "/api/sources/zqx2000_x",
          body = """{"title":"x","edges":[{"dst":"zqbeta2001_cove","kind":"references","src":"zqgamma1975_kings"}]}"""
        )
      )
    case "put refused: strict, a formatting error" =>
      Some(put(path = "/api/sources/zqx2000_x?strict=true", body = """{"title":"x","notes":"<div> never closed"}"""))
    case _ => None

  private def quoted(text: String): String =
    "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""

  private def strings(values: Vector[String]): String = values.map(quoted).mkString("[", ",", "]")

  private def finding(
      claim: String,
      lon: Double,
      lat: Double,
      from: Long,
      to: Long,
      region: String,
      tags: Vector[String],
      confidence: String
  ): String =
    s"""{"claim":${quoted(claim)},"region":${quoted(region)},"lon":$lon,"lat":$lat,"periodStart":$from,""" +
      s""""periodEnd":$to,"periodName":"Zq period","tags":${strings(tags)},"confidence":${quoted(confidence)}}"""

  private def edge(dst: String, kind: String): String = s"""{"dst":${quoted(dst)},"kind":${quoted(kind)}}"""

  private def source(
      title: String,
      year: Int,
      authors: Vector[String],
      body: String,
      findings: Vector[String],
      tags: Vector[String],
      topics: Vector[String],
      status: String,
      edges: Vector[String]
  ): String =
    Vector(
      s""""title":${quoted(title)}""",
      s""""authors":${strings(authors)}""",
      s""""year":$year""",
      """"venue":"Journal of Zq Studies"""",
      s""""status":${quoted(status)}""",
      s""""topics":${strings(topics)}""",
      """"regions":["Zqland"]""",
      s""""tags":${strings(tags)}""",
      """"periodStart":-1700""",
      """"periodEnd":-1100""",
      s""""summary":${quoted(s"A study of $title.")}""",
      s""""body":${quoted(body)}""",
      s""""notes":${quoted(s"Notes on $title.")}""",
      s""""findings":${findings.mkString("[", ",", "]")}""",
      s""""edges":${edges.mkString("[", ",", "]")}"""
    ).mkString("{", ",", "}")

  private def alpha: String = source(
    title = "The Walls of Zqtell",
    year = 1990,
    authors = Vector("Zqauthor, Ann", "Zqwriter, Bo"),
    body = "# Zqtell\n\n## The walls\n\nThe walls of Zqtell were raised in the Zq period; the Ḫattuša-style gate " +
      "faced the “sea road”.\nThe sea peoples came to Zqtell — twice — and the walls of Zqtell fell.\n\n" +
      "## The harbour\n\nThe harbour of Zqcove sent tin and copper to Zqtell.\n\n## References\n\n" +
      "Zqauthor 1950; Zqtell excavations.\n",
    findings = Vector(
      finding(
        claim = "the walls of Zqtell were raised around 1500 BC",
        lon = 34.6,
        lat = 40.0,
        from = -1520L,
        to = -1480L,
        region = "Zqtell",
        tags = Vector("zq-claim"),
        confidence = "high"
      ),
      finding(
        claim = "Zqcove sent tin to Zqtell",
        lon = 35.5,
        lat = 39.2,
        from = -1400L,
        to = -1300L,
        region = "Zqcove",
        tags = Vector("zq-trade"),
        confidence = "high"
      ),
      finding(
        claim = "the sea peoples reached Zqtell",
        lon = 34.61,
        lat = 40.01,
        from = -1200L,
        to = -1180L,
        region = "Zqtell",
        tags = Vector("zq-claim"),
        confidence = "contested"
      )
    ),
    tags = Vector("zq-walls", "zq-oracle"),
    topics = Vector("bronze age", "fortification"),
    status = "current",
    edges = Vector(
      edge(dst = "zqbeta2001_cove", kind = "references"),
      edge(dst = "zq_article", kind = "references"),
      edge(dst = "zqgamma1975", kind = "challenges")
    )
  )

  private def beta: String = source(
    title = "The Harbour at Zqcove",
    year = 2001,
    authors = Vector("Zqwriter, Bo"),
    body = "# Zqcove\n\nThe harbour at Zqcove traded tin with the islands. Ships of Zqcove reached the Zqisles.\n",
    findings = Vector(
      finding(
        claim = "Zqcove traded tin with the islands",
        lon = 35.5,
        lat = 39.2,
        from = -1450L,
        to = -1250L,
        region = "Zqcove",
        tags = Vector("zq-trade"),
        confidence = "high"
      ),
      finding(
        claim = "ships of Zqcove reached the Zqisles",
        lon = 178.0,
        lat = -17.0,
        from = -1300L,
        to = -1200L,
        region = "Zqisles",
        tags = Vector("zq-claim"),
        confidence = "high"
      )
    ),
    tags = Vector("zq-trade", "zq-oracle"),
    topics = Vector("bronze age", "trade"),
    status = "contested",
    edges = Vector(edge(dst = "zqalpha1990_tell", kind = "refutes"))
  )

  private def gamma: String = source(
    title = "Kings of Zqland",
    year = 1975,
    authors = Vector("Zqauthor, Ann"),
    body = "# Kings of Zqland\n\nThe kings of Zqland ruled from Zqtell; a later dynasty moved the court to Zqcove.\n",
    findings = Vector(
      finding(
        claim = "the kings of Zqland ruled from Zqtell",
        lon = 34.6,
        lat = 40.0,
        from = -1600L,
        to = -1400L,
        region = "Zqland",
        tags = Vector("zq-claim"),
        confidence = "high"
      )
    ),
    tags = Vector("zq-kings", "zq-oracle"),
    topics = Vector("kingship"),
    status = "superseded",
    edges = Vector(edge(dst = "zqalpha1990_tell", kind = "superseded_by"))
  )

  private def delta: String = source(
    title = "A Lost Report",
    year = 2010,
    authors = Vector("Zqother, Cy"),
    body = "# A lost report\n\nNothing of Zqtell survives here.\n",
    findings = Vector(
      finding(
        claim = "nothing survives",
        lon = 34.7,
        lat = 40.1,
        from = -1300L,
        to = -1200L,
        region = "Zqtell",
        tags = Vector("zq-claim"),
        confidence = "high"
      )
    ),
    tags = Vector("zq-oracle"),
    topics = Vector("archive"),
    status = "current",
    edges = Vector(edge(dst = "zqalpha1990_tell", kind = "cites"))
  )

  private def epsilon: String = source(
    title = "A Cited Survey",
    year = 1999,
    authors = Vector("Zqother, Cy"),
    body = "# Survey\n\nThe survey of Zqcove.\n",
    findings = Vector.empty,
    tags = Vector("zq-oracle"),
    topics = Vector("survey"),
    status = "current",
    edges = Vector.empty
  )
