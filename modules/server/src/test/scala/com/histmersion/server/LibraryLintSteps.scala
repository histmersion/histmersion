package com.histmersion
package server

object LibraryLintSteps:
  final case class Put(title: String, year: Option[Int], fields: Vector[(String, String)])

  def body: String =
    "# Zxtown\n\n## The walls\n\nThe walls of Zxtown were raised in the Zx period.\n\n## The gate\n\nThe gate faced the sea.\n"

  def request(step: String): Option[LibraryWrittenSteps.Request] =
    val citekey = step.stripPrefix("put ")
    imports
      .get(step)
      .orElse(
        puts
          .get(citekey)
          .filter(_ => step.startsWith("put "))
          .map(put => LibraryWrittenSteps.Request(method = "PUT", path = s"/api/sources/$citekey", body = source(put)))
      )

  private def feature(id: String, title: String, geometry: String): String =
    s"""{"@id":"$id","type":"Feature","properties":{"title":"$title"},"geometry":$geometry}"""

  private def pointAt(lon: Double, lat: Double): String = s"""{"type":"Point","coordinates":[$lon,$lat]}"""

  private def imports: Map[String, LibraryWrittenSteps.Request] =
    val sites = (1 to 4).map(i =>
      feature(
        id = s"zx_pt$i",
        title = if i == 1 then "Zxville" else s"Zxpoint $i",
        geometry = pointAt(lon = 30.0, lat = 30.0)
      )
    )
    val fort = feature(id = "zx_fort", title = "Zxfort", geometry = pointAt(lon = 33.0, lat = 36.0))
    val ville = feature(
      id = "zx_ville",
      title = "Zxville",
      geometry = """{"type":"Polygon","coordinates":[[[40.0,40.0],[42.0,40.0],[42.0,42.0],[40.0,42.0],[40.0,40.0]]]}"""
    )
    def collection(features: Seq[String]): String =
      features.mkString("""{"type":"FeatureCollection","features":[""", ",", "]}")
    Map(
      "places import sites" -> LibraryWrittenSteps.Request(
        method = "POST",
        path = "/api/places/import?kind=site",
        body = collection(sites :+ fort)
      ),
      "places import regions" -> LibraryWrittenSteps.Request(
        method = "POST",
        path = "/api/places/import?kind=region",
        body = collection(Vector(ville))
      )
    )

  private def quoted(text: String): String =
    "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""

  private def strings(values: String*): String = values.map(quoted).mkString("[", ",", "]")

  private def source(put: Put): String =
    val defaults = Vector(
      "title" -> quoted(put.title),
      "authors" -> strings("Zxauthor, Ann"),
      "venue" -> quoted("Zx Review"),
      "status" -> quoted("current"),
      "topics" -> strings("bronze age"),
      "regions" -> strings("Zxland"),
      "tags" -> strings("zx-oracle"),
      "periodStart" -> "-1500",
      "periodEnd" -> "-1200",
      "summary" -> quoted(s"On ${put.title}."),
      "notes" -> quoted(s"Notes on ${put.title}.")
    ) ++ put.year.map(written => "year" -> written.toString)
    val named = put.fields.map((key, _) => key).toSet
    (defaults.filterNot((key, _) => named.contains(key)) ++ put.fields)
      .map((key, json) => s"${quoted(key)}:$json")
      .mkString("{", ",", "}")

  private def finding(claim: String, at: Option[(Double, Double)], dated: Boolean, region: Option[String]): String =
    (Vector(s""""claim":${quoted(claim)}""", s""""tags":${strings("zx-claim")}""", """"confidence":"high"""") ++
      region.map(name => s""""region":${quoted(name)}""") ++
      at.toVector.flatMap((lon, lat) => Vector(s""""lon":$lon""", s""""lat":$lat""")) ++
      Option.when(dated)(""""periodStart":-1500,"periodEnd":-1400,"periodName":"Zx"""")).mkString("{", ",", "}")

  private def findings(listed: String*): (String, String) = "findings" -> listed.mkString("[", ",", "]")

  private def one: (String, String) =
    findings(finding(claim = "a claim", at = Some((34.6, 40.0)), dated = true, region = Some("Zxland")))

  private def edges(listed: (String, String)*): String =
    listed.map((dst, kind) => s"""{"dst":${quoted(dst)},"kind":${quoted(kind)}}""").mkString("[", ",", "]")

  private def puts: Map[String, Put] = Map(
    "zxa2001_edges" -> Put(
      title = "Edges",
      year = Some(2001),
      fields = Vector(
        one,
        "edges" -> edges("zxnobody1900_lost" -> "references", "zxb2002" -> "cites")
      )
    ),
    "zxb2002_nofindings" -> Put(title = "No findings", year = Some(2002), fields = Vector.empty),
    "zxc2003_noperiod" -> Put(
      title = "No period",
      year = Some(2003),
      fields = Vector(one, "periodStart" -> "null", "periodEnd" -> "null")
    ),
    "zxd2004_noregions" -> Put(title = "No regions", year = Some(2004), fields = Vector(one, "regions" -> "[]")),
    "zxe2005_nosummary" -> Put(
      title = "No summary",
      year = Some(2005),
      fields = Vector(one, "summary" -> quoted("  "))
    ),
    "zxf2006_unassessed" -> Put(
      title = "Unassessed",
      year = Some(2006),
      fields = Vector(one, "status" -> quoted("unassessed"))
    ),
    "zxg2007_doia" -> Put(title = "Doi A", year = Some(2007), fields = Vector(one, "doi" -> quoted("10.9999/zx.dup"))),
    "zxh2008_doib" -> Put(title = "Doi B", year = Some(2008), fields = Vector(one, "doi" -> quoted("10.9999/ZX.DUP"))),
    "zxi2009_stale" -> Put(title = "Stale chunks", year = Some(2009), fields = Vector(one, "body" -> quoted(body))),
    "zxj2010_findings" -> Put(
      title = "Undated and unlocated",
      year = Some(2010),
      fields = Vector(
        findings(
          finding(claim = "an undated claim", at = Some((34.6, 40.0)), dated = false, region = Some("Zxland")),
          finding(claim = "an unlocated claim", at = None, dated = true, region = None)
        )
      )
    ),
    "zxk2011_figures" -> Put(
      title = "Legacy figures",
      year = Some(2011),
      fields = Vector(one, "body" -> quoted("# F\n\n![a figure](md/zxk/figures/fig1.png)\n"))
    ),
    "zxl2012_tags" -> Put(
      title = "Tags",
      year = Some(2012),
      fields = Vector(one, "tags" -> strings("Zx Oracle", "zx_tag"))
    ),
    "zxm2013_noyear" -> Put(title = "No year", year = None, fields = Vector(one)),
    "zxn2014_mismatch" -> Put(title = "Year mismatch", year = Some(2016), fields = Vector(one)),
    "zxo2015_pipe" -> Put(
      title = "Author pipe",
      year = Some(2015),
      fields = Vector(one, "authors" -> strings("Zxauthor, Ann | Zxwriter, Bo"))
    ),
    "zxp2016_superseded" -> Put(
      title = "Superseded",
      year = Some(2016),
      fields = Vector(one, "status" -> quoted("superseded"))
    ),
    "zxq2017_notes" -> Put(
      title = "Note format",
      year = Some(2017),
      fields = Vector(one, "notes" -> quoted("<div> never closed"))
    ),
    "zxr2018_orphan" -> Put(title = "Orphan", year = Some(2018), fields = Vector(one)),
    "zxs2019_places" -> Put(
      title = "Places",
      year = Some(2019),
      fields = Vector(
        findings(
          finding(
            claim = "at Zxville, as the old geocoder placed it",
            at = Some((30.0, 30.0)),
            dated = true,
            region = Some("Zxville")
          ),
          finding(claim = "at Zxfort, with no point", at = None, dated = true, region = Some("Zxfort")),
          finding(
            claim = "on a grid square's centre, named nowhere",
            at = Some((22.5, 37.5)),
            dated = true,
            region = Some("Zxnowhere")
          )
        )
      )
    )
  )
