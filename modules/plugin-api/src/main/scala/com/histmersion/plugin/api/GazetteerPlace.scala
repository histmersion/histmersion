package com.histmersion
package plugin.api

import scala.language.experimental.safe

final case class GazetteerPlace(
    id: GazetteerPlace.Id,
    label: GazetteerPlace.Label,
    kind: GazetteerPlace.Kind,
    geometry: Option[GazetteerPlace.Geometry] = None,
    period: Option[Period] = None,
    open: Option[GazetteerOpenSide] = None,
    source: Option[GazetteerPlace.Source] = None,
    properties: Option[GazetteerPlace.Properties] = None,
    names: Vector[GazetteerName] = Vector.empty,
    relations: Vector[GazetteerRelation] = Vector.empty
) derives CanEqual

object GazetteerPlace:
  type Id = Id.T
  object Id extends Plugin.Value[String]
  type Label = Label.T
  object Label extends Plugin.Value[String]
  type Kind = Kind.T
  object Kind extends Plugin.Value[String]
  type Geometry = Geometry.T
  object Geometry extends Plugin.Value[String]
  type Source = Source.T
  object Source extends Plugin.Value[String]
  type Properties = Properties.T
  object Properties extends Plugin.Value[String]
