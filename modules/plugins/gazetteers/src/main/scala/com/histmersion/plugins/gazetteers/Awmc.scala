package com.histmersion
package plugins.gazetteers

import plugin.api.{GazetteerName, GazetteerPlace, GazetteerRights, GazetteerSource, Http, Json, Licence, Plugin, Text}

final class Awmc(val url: Http.Url, licenceUrl: GazetteerRights.LicenceUrl) extends DownloadedGazetteer:
  def title: GazetteerSource.Title = GazetteerSource.Title("AWMC classical-world regional names and features")
  override def description: GazetteerSource.Description =
    GazetteerSource.Description("AWMC classical-world regional names and features (ODbL, ~2600 features)")
  def rights: GazetteerRights = GazetteerRights(
    Licence("ODbL"),
    GazetteerRights.Credit("Ancient World Mapping Center (UNC), ODbL"),
    Some(licenceUrl)
  )

  def read(json: Json): Either[Plugin.Failure, Vector[GazetteerPlace]] =
    DownloadedGazetteer.features(json).map(_.flatMap(feature))

  private def feature(json: Json): Option[GazetteerPlace] =
    for
      fields <- json.asObject
      props <- fields("properties").flatMap(_.asObject)
      label <- DownloadedGazetteer.text(props, "TITLE", "title", "name", "NAME")
    yield
      val pid = DownloadedGazetteer.text(props, "PID")
      val category = DownloadedGazetteer.text(props, "P_TYPE", "TYPE", "type").getOrElse("region")
      val kind = Text.lower(category) match
        case "mountain" | "plain" | "island" | "labeled feature" => "feature"
        case _                                                   => "region"
      val metadata = Vector("awmcType" -> Json.string(category)) ++
        pid.map(id => "pleiadesId" -> Json.string(id)) ++
        DownloadedGazetteer.text(props, "NOTES", "notes").map(note => "notes" -> Json.string(note)) ++
        DownloadedGazetteer.text(props, "CREATOR", "creator").map(creator => "creator" -> Json.string(creator))
      GazetteerPlace(
        id = GazetteerPlace.Id.of(
          pid.fold(s"awmc_${DownloadedGazetteer.slug(GazetteerName.Name.of(label))}")(p => s"awmc_pleiades_$p")
        ),
        label = GazetteerPlace.Label.of(label),
        kind = GazetteerPlace.Kind.of(kind),
        geometry = fields("geometry").filterNot(_.isNull).map(g => GazetteerPlace.Geometry.of(g.render)),
        properties = Some(GazetteerPlace.Properties.of(Json.obj(metadata).render)),
        names = Vector(GazetteerName(GazetteerName.Name.of(label)))
      )
