package com.histmersion
package fixtures.testkitprobe

import plugin.api.{GazetteerName, GazetteerPlace, GazetteerRights, GazetteerSource, Http, Licence, Plugin}

import scala.language.experimental.captureChecking

final class GazetteerProbe(entry: Http.Url, retained: Http^) extends GazetteerSource:
  def title: GazetteerSource.Title = GazetteerSource.Title("Crafted places")
  def rights: GazetteerRights = GazetteerRights(Licence("CC0-1.0"), GazetteerRights.Credit("Crafted fixture"))
  def fetch(http: Http^): Either[Plugin.Failure, Vector[GazetteerPlace]] =
    retained
      .get(entry, Vector.empty)
      .flatMap(_ => http.get(entry, Vector.empty))
      .map(_ =>
        Vector(
          GazetteerPlace(
            GazetteerPlace.Id("fixture"),
            GazetteerPlace.Label("Crafted place"),
            GazetteerPlace.Kind("site"),
            names = Vector(GazetteerName(GazetteerName.Name("Crafted place")))
          )
        )
      )
