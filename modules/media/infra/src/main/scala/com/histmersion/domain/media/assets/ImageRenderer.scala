package com.histmersion
package domain.media.assets

import kernel.boundary.raster.{IiifProfile, Image}

import io.scalaland.chimney.dsl.*

object ImageRenderer extends Iiif.Renderer:
  def profile: Iiif.Profile = IiifProfile.level1.transformInto[Iiif.Profile]
  def info(bytes: Bytes, budget: Iiif.Budget): Either[Iiif.Problem, Iiif.Extent] =
    Image
      .decode(Bytes.vector(bytes), budget.transformInto[Image.Budget])
      .left
      .map(problem)
      .map(_.extent.transformInto[Iiif.Extent])

  def image(bytes: Bytes, request: Iiif.Request, budget: Iiif.Budget): Either[Iiif.Problem, Bytes] =
    val limits = budget.transformInto[Image.Budget]
    for
      decoded <- Image.decode(Bytes.vector(bytes), limits).left.map(problem)
      region <- request.region.resolve(decoded.extent.transformInto[Iiif.Extent])
      size <- request.size.resolve(region.extent)
      encoded <- decoded
        .render(
          region.transformInto[Image.Crop],
          size.transformInto[Image.Extent],
          request.format.transformInto[Image.Format],
          limits
        )
        .left
        .map(problem)
    yield Bytes.from(encoded)

  private def problem(value: Image.Problem): Iiif.Problem =
    value
      .into[Iiif.Problem]
      .withEnumCaseRenamed[Image.Problem.Unsupported.type, Iiif.Problem.Corrupt.type]
      .withEnumCaseRenamed[Image.Problem.Region.type, Iiif.Problem.Outside.type]
      .transform
