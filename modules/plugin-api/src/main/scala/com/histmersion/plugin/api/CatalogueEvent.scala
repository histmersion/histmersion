package com.histmersion
package plugin.api

import scala.language.experimental.safe

final case class CatalogueEvent(
    id: CatalogueEvent.Id,
    url: CatalogueEvent.Url,
    label: CatalogueEvent.Label,
    kind: CatalogueEvent.Kind,
    notBefore: Option[Year],
    notAfter: Option[Year],
    beginBy: Option[Year] = None,
    endFrom: Option[Year] = None,
    lat: Option[Latitude] = None,
    lon: Option[Longitude] = None,
    historicity: CatalogueEvent.Historicity = CatalogueEvent.Historicity("attested"),
    vei: Option[CatalogueEvent.Vei] = None,
    magnitude: Option[CatalogueEvent.Magnitude] = None,
    deaths: Option[CatalogueEvent.Deaths] = None,
    wikidata: Option[WikidataId] = None,
    names: Vector[CatalogueEvent.Names] = Vector.empty,
    description: Option[CatalogueEvent.Description] = None,
    group: Option[CatalogueEvent.Group] = None,
    central: Option[Year] = None,
    plusMinus: Option[CatalogueEvent.PlusMinus] = None,
    datingMethod: Option[CatalogueEvent.DatingMethod] = None,
    raw: Option[CatalogueEvent.Raw] = None
) derives CanEqual

object CatalogueEvent:
  type Id = Id.T
  object Id extends Plugin.Value[String]
  type Url = Url.T
  object Url extends Plugin.Value[String]
  type Label = Label.T
  object Label extends Plugin.Value[String]
  type Kind = Kind.T
  object Kind extends Plugin.Value[String]
  type Historicity = Historicity.T
  object Historicity extends Plugin.Value[String]
  type Vei = Vei.T
  object Vei extends Plugin.Value[Int]
  type Magnitude = Magnitude.T
  object Magnitude extends Plugin.Value[Double]
  type Deaths = Deaths.T
  object Deaths extends Plugin.Value[Long]
  type Names = Names.T
  object Names extends Plugin.Value[String]
  type Description = Description.T
  object Description extends Plugin.Value[String]
  type Group = Group.T
  object Group extends Plugin.Value[String]
  type PlusMinus = PlusMinus.T
  object PlusMinus extends Plugin.Value[Long]
  type DatingMethod = DatingMethod.T
  object DatingMethod extends Plugin.Value[String]
  type Raw = Raw.T
  object Raw extends Plugin.Value[String]
