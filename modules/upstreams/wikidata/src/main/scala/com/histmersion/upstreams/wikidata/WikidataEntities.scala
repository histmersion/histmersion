package com.histmersion
package upstreams.wikidata

import plugin.api.{Http, Json, Plugin, Text, WikidataId}

object WikidataEntities:
  type Api = Api.T
  object Api extends Plugin.Value[String]
  type Maxlag = Maxlag.T
  object Maxlag extends Plugin.Value[Int]

  def url(api: Api, ids: Vector[WikidataId], maxlag: Maxlag): Http.Url =
    val lag = if maxlag.plain > 0 then s"&maxlag=${maxlag.plain}" else ""
    val joined = Text.form(ids.map(_.plain).mkString("|"))
    Http.Url.of(s"${api.plain}?action=wbgetentities&format=json&formatversion=2&props=claims&ids=$joined$lag")

  def read(
      body: Http.Answer.Body,
      props: Set[WikidataStatement.Property]
  ): Either[Plugin.Failure, Map[WikidataId, WikidataItem]] =
    Json.parse(body.plain).flatMap(items(_, props))

  def claims(
      body: Http.Answer.Body,
      property: WikidataStatement.Property
  ): Either[Plugin.Failure, Map[WikidataId, Vector[WikidataId]]] =
    Json.parse(body.plain).flatMap { parsed =>
      parsed.asObject
        .filter(_("error").isEmpty)
        .flatMap(_("entities"))
        .flatMap(_.asObject)
        .toRight(garbled)
        .map(
          _.fields
            .flatMap { (id, value) =>
              value.asObject.filter(_("missing").isEmpty).map { entity =>
                val entries = entity("claims")
                  .flatMap(_.asObject)
                  .flatMap(_(property.plain))
                  .flatMap(_.asArray)
                  .getOrElse(Vector.empty)
                val ids = entries
                  .sortBy(entry =>
                    if entry.asObject.flatMap(_("rank")).flatMap(_.asString).contains("preferred") then 0 else 1
                  )
                  .flatMap { entry =>
                    for
                      fields <- entry.asObject
                      if fields("rank").flatMap(_.asString).forall(_ != "deprecated")
                      snak <- fields("mainsnak").flatMap(_.asObject)
                      if snak("snaktype").flatMap(_.asString).forall(_ == "value")
                      data <- snak("datavalue").flatMap(_.asObject)
                      item <- data("value").flatMap(_.asObject)
                      raw <- item("id").flatMap(_.asString)
                      if raw.matches("Q[1-9][0-9]*")
                    yield WikidataId.of(raw)
                  }
                WikidataId.of(id) -> ids.distinct
              }
            }
            .toMap
        )
    }

  def items(json: Json, props: Set[WikidataStatement.Property]): Either[Plugin.Failure, Map[WikidataId, WikidataItem]] =
    json.asObject.toRight(garbled).flatMap { document =>
      if document("error").isDefined then Left(garbled)
      else
        Right(
          document("entities")
            .flatMap(_.asObject)
            .toVector
            .flatMap(_.fields)
            .flatMap { (key, entity) =>
              entity.asObject.filter(_("missing").isEmpty).map { fields =>
                val claims = fields("claims").flatMap(_.asObject)
                def statements(property: WikidataStatement.Property): Vector[WikidataStatement] =
                  claims.flatMap(_(property.plain)).flatMap(_.asArray).getOrElse(Vector.empty).zipWithIndex.flatMap {
                    (entry, index) =>
                      for
                        fields <- entry.asObject
                        rank = fields("rank").flatMap(_.asString).getOrElse("normal")
                        if rank != "deprecated"
                        snak <- fields("mainsnak").flatMap(_.asObject)
                        if snak("snaktype").flatMap(_.asString).forall(_ == "value")
                        data <- snak("datavalue").flatMap(_.asObject)
                        file <- data("value").flatMap(_.asString).map(_.trim).filter(_.nonEmpty)
                      yield WikidataStatement(
                        property,
                        WikidataStatement.File.of(file),
                        WikidataStatement.Preferred.of(rank == "preferred"),
                        WikidataStatement.Order.of(index)
                      )
                  }
                val pictures = props.toVector.sorted[WikidataStatement.Property].flatMap(statements)
                val category = WikidataStatement
                  .best(statements(WikidataStatement.Property("P373")), WikidataStatement.BestPer(1))
                  .headOption
                  .map(st => WikidataItem.CommonsCategory.of(st.file.plain))
                val id = WikidataId.of(key)
                id -> WikidataItem(id, pictures, category)
              }
            }
            .toMap
        )
    }

  private def garbled: Plugin.Failure = Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)
