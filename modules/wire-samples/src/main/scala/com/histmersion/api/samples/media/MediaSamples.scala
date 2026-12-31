package com.histmersion
package api.samples.media

import api.media.assets.Asset
import api.media.pictures.Picture
import api.samples.WireSample
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.UUID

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

  private object Ident extends Newtype[UUID, Pure]:
    def first: T = carry(UUID(0L, 1L))

  def picture: Picture =
    val uid = Asset.Uid.lift.rewrapped(Ident.first)
    Picture(
      uid = uid,
      revision = Asset.Revision(1L),
      name = Asset.Name("lion-gate.jpg"),
      mime = Asset.Mime("image/jpeg"),
      bytes = Asset.ByteCount(1024L),
      citekey = None,
      provider = Some(Picture.Provider("fixture")),
      providerKey = None,
      width = None,
      height = None,
      kind = Some(Asset.Kind.Photo),
      caption = Some(Asset.Caption("The Lion Gate")),
      license = Some(Asset.License("CC BY")),
      licenseUrl = None,
      author = None,
      credit = Some(Picture.Credit("Museum")),
      sourceUrl = None,
      originalUrl = None,
      retrievedAt = None,
      thumbUrl = None,
      fileUrl = Picture.Url.file(uid),
      targets = Vector.empty
    )

  def picturesPage: Picture.Page =
    Picture.Page(total = Picture.Count(1), items = Vector(picture), offset = Picture.Offset(0), next = None)

  def exported: Vector[WireSample] = Vector(
    WireSample.of(WireSample.File("media/facets"), facets),
    WireSample.of(WireSample.File("media/pictures-page"), picturesPage)
  )
