package com.histmersion
package plugins.gazetteers

import plugin.api.{GazetteerName, GazetteerPlace, GazetteerRights, GazetteerSource, Http, Json, Licence, Plugin, Text}

final class ChronOntology(val url: Http.Url) extends DownloadedGazetteer:
  def title: GazetteerSource.Title = GazetteerSource.Title("ChronOntology named periods")
  override def description: GazetteerSource.Description =
    GazetteerSource.Description("ChronOntology named periods (DAI, open access, ~14K periods)")
  def rights: GazetteerRights =
    GazetteerRights(Licence("open access"), GazetteerRights.Credit("ChronOntology (DAI), open access"))

  def read(json: Json): Either[Plugin.Failure, Vector[GazetteerPlace]] =
    json.asObject.flatMap(_("results")).flatMap(_.asArray).toRight(DownloadedGazetteer.garbled).map(_.flatMap(result))

  private def result(json: Json): Option[GazetteerPlace] =
    for
      wrapper <- json.asObject
      resource <- wrapper("resource").flatMap(_.asObject)
      id <- DownloadedGazetteer.text(resource, "id")
      names <- resource("names").flatMap(_.asObject)
      label <- names("en")
        .flatMap(_.asArray)
        .flatMap(_.headOption)
        .flatMap(_.asString)
        .orElse(
          names.fields.iterator.flatMap((_, values) => values.asArray.toVector.flatten.flatMap(_.asString)).nextOption()
        )
      if label.nonEmpty
    yield
      val types = resource("types").flatMap(_.asArray).getOrElse(Vector.empty).flatMap(_.asString).map(Text.lower)
      val kind = if types.contains("political") then "polity"
      else if types.exists(t => t == "geological" || t == "climatological") then "feature"
      else "region"
      val timespan = resource("hasTimespan").flatMap(_.asArray).flatMap(_.headOption).flatMap(_.asObject)
      def year(side: String, outer: String): Option[Long] =
        timespan
          .flatMap(_(side))
          .flatMap(_.asObject)
          .flatMap(fields =>
            DownloadedGazetteer
              .text(fields, "at")
              .flatMap(_.trim.toLongOption)
              .orElse(DownloadedGazetteer.text(fields, outer).flatMap(_.trim.toLongOption))
          )
      val begin = year(side = "begin", outer = "notBefore")
      val end = year(side = "end", outer = "notAfter")
      val period = for
        first <- begin.orElse(end); last <- end.orElse(begin);
        span <- DownloadedGazetteer.period(first = first, last = last)
      yield span
      val region = wrapper("regions")
        .flatMap(_.asArray)
        .toVector
        .flatten
        .flatMap(_.asObject)
        .flatMap(fields => DownloadedGazetteer.text(fields, "en", "de"))
        .headOption
      GazetteerPlace(
        id = GazetteerPlace.Id.of(s"chrono_$id"),
        label = GazetteerPlace.Label.of(label),
        kind = GazetteerPlace.Kind.of(kind),
        period = period,
        properties = Some(
          GazetteerPlace.Properties.of(
            Json.obj(Vector("chronontologyId" -> Json.string(id)) ++ region.map(r => "region" -> Json.string(r))).render
          )
        ),
        names = names.fields.flatMap((lang, values) =>
          values.asArray.toVector.flatten
            .flatMap(_.asString)
            .map(name => GazetteerName(GazetteerName.Name.of(name), GazetteerName.Lang.of(lang)))
        )
      )
