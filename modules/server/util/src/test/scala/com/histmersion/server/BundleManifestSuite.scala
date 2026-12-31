package com.histmersion
package server

import domain.kernel.entity.Id
import util.data.exchange.{Bundle, BundleEncoding, ManifestEncoding}
import util.database.Schema
import util.storage.Content

import munit.FunSuite

import java.util.UUID

final class BundleManifestSuite extends FunSuite:
  test("wire derivation requires the manifest file collection and preserves legacy archive bytes"):
    val manifest = Bundle.Manifest(
      Bundle.Format.current,
      Bundle.Version.current,
      Schema.Version("116"),
      Id.of[Bundle](UUID(0L, 1L)),
      Bundle.Instance(TestComposition.origin, None),
      since = None,
      asOf = None,
      Vector.empty,
      Bundle.Blobs(Bundle.Blobs.Count(0), Bundle.Bytes(0L)),
      Bundle.Reference(
        places = Bundle.Reference.Count(0),
        placesDigest = None,
        periods = Bundle.Reference.Count(0),
        periodsDigest = None
      )
    )
    val codec = BundleEncoding.withManifests(ManifestEncoding())
    val bytes = codec.manifest(manifest)
    assertEquals(codec.manifest(bytes), Right(manifest))
    assertEquals(bytes, BundleEncoding.manifest(manifest))
    val missing = Content.from(bytes.iterator).text.replace("\"files\":[],", "")
    assertEquals(
      codec.manifest(Content.utf8(missing).toBytes.toVector).left.map(_.head),
      Left(Bundle.Refused.InvalidManifest)
    )
