package com.histmersion
package plugins.gazetteers

import plugin.api.{
  GazetteerName,
  GazetteerPlace,
  GazetteerRelation,
  GazetteerRights,
  GazetteerSource,
  Http,
  Json,
  Licence,
  Plugin
}

import scala.language.experimental.captureChecking

final class Cliopatria(val url: Http.Url, licenceUrl: GazetteerRights.LicenceUrl) extends DownloadedGazetteer:
  def title: GazetteerSource.Title = GazetteerSource.Title("Seshat Cliopatria polity polygons")
  override def description: GazetteerSource.Description =
    GazetteerSource.Description("Seshat Cliopatria polity polygons (CC BY 4.0, ~13K features from 3400 BCE)")
  def rights: GazetteerRights = GazetteerRights(
    Licence("CC BY 4.0"),
    GazetteerRights.Credit("Cliopatria (Seshat Databank), CC BY 4.0"),
    Some(licenceUrl)
  )

  override def fetch(http: Http^): Either[Plugin.Failure, Vector[GazetteerPlace]] =
    super.fetch(http).map(items => parents(items) ++ items)

  def read(json: Json): Either[Plugin.Failure, Vector[GazetteerPlace]] =
    DownloadedGazetteer.features(json).map(_.zipWithIndex.flatMap(feature))

  private def feature(json: Json, ordinal: Int): Option[GazetteerPlace] =
    for
      fields <- json.asObject
      props <- fields("properties").flatMap(_.asObject)
      label <- DownloadedGazetteer.text(props, "Name")
    yield
      def year(key: String): Option[Long] = props(key).flatMap(j => j.asLong.orElse(j.asString.flatMap(_.toLongOption)))
      val first = year("FromYear")
      val last = year("ToYear")
      val slug = DownloadedGazetteer.slug(GazetteerName.Name.of(label))
      val id = (first, last) match
        case (Some(a), Some(b)) => s"cliopatria_${slug}_${a}_$b"
        case _                  => s"cliopatria_${slug}_$ordinal"
      val period = for a <- first; b <- last; p <- DownloadedGazetteer.period(first = a, last = b) yield p
      val member = DownloadedGazetteer.text(props, "MemberOf")
      val metadata =
        Vector("Wikidata" -> "wikidata", "Wikipedia" -> "wikipedia", "SeshatID" -> "seshatId", "MemberOf" -> "memberOf")
          .flatMap((key, target) => DownloadedGazetteer.text(props, key).map(value => target -> Json.string(value)))
      GazetteerPlace(
        id = GazetteerPlace.Id.of(id),
        label = GazetteerPlace.Label.of(label),
        kind = GazetteerPlace.Kind("polity"),
        geometry = fields("geometry").filterNot(_.isNull).map(g => GazetteerPlace.Geometry.of(g.render)),
        period = period,
        properties = Option.when(metadata.nonEmpty)(GazetteerPlace.Properties.of(Json.obj(metadata).render)),
        names = Vector(GazetteerName(GazetteerName.Name.of(label))),
        relations = (Vector(s"cliopatria_$slug") ++ member.map(m =>
          s"cliopatria_${DownloadedGazetteer.slug(GazetteerName.Name.of(m))}"
        ))
          .map(parent =>
            GazetteerRelation(GazetteerRelation.ChildId.of(id), GazetteerRelation.ParentId.of(parent), period = period)
          )
      )

  def parents(items: Vector[GazetteerPlace]): Vector[GazetteerPlace] =
    val relations = items.flatMap(_.relations)
    val present = items.map(_.id.plain).toSet
    val spans = relations.groupMap(_.parentId)(_.period).view.mapValues(_.flatten).toMap
    relations.map(_.parentId).distinct.filter(id => id.plain.startsWith("cliopatria_") && !present(id.plain)).map {
      id =>
        val dated = spans.getOrElse(id, Vector.empty)
        val period = for
          begin <- dated.map(_.start.plain.toLong).minOption
          end <- dated.map(_.end.plain.toLong).maxOption
          span <- DownloadedGazetteer.period(first = begin, last = end)
        yield span
        GazetteerPlace(
          GazetteerPlace.Id.of(id.plain),
          GazetteerPlace.Label.of(id.plain.stripPrefix("cliopatria_").replace('_', ' ')),
          GazetteerPlace.Kind("polity"),
          period = period
        )
    }
