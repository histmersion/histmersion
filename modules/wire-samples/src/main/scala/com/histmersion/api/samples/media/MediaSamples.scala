package com.histmersion
package api.samples.media

import api.media.pictures.Picture
import api.samples.WireSample

object MediaSamples:
  def facets: Picture.Facets =
    Picture.Facets(
      providers = Vector(
        Picture.Facet(key = Picture.Filter("fixture"), n = Picture.Count(1), allowed = Picture.Allowed(literal = true))
      ),
      licences = Vector(
        Picture.Facet(key = Picture.Filter("CC BY"), n = Picture.Count(1), allowed = Picture.Allowed(literal = true))
      )
    )

  def exported: Vector[WireSample] = Vector(WireSample.of(WireSample.File("media/facets"), facets))
