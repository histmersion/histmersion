package com.histmersion
package kernel.boundary.raster

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class IiifProfile(context: IiifProfile.PublicUrl, protocol: IiifProfile.PublicUrl)

object IiifProfile:
  type PublicUrl = PublicUrl.T
  object PublicUrl extends Newtype[String, Pure]

  def level1: IiifProfile = IiifProfile(
    context = PublicUrl("http://iiif.io/api/image/3/context.json"),
    protocol = PublicUrl("http://iiif.io/api/image")
  )
