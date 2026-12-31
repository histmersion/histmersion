package com.histmersion
package server

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.library.sources.Samples
import util.data.exchange.{Bundle, BundleEncoding, ManifestEncoding}
import util.database.Schema

import munit.FunSuite

import java.util.UUID

final class CatalogueReferenceSuite extends FunSuite:
  import CatalogueContributionSuite.{fixture, Twin}

  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)

  Twin.values.foreach { twin =>
    test(s"${twin.label}: empty seed fingerprints survive a native manifest round trip"):
      fixture(twin, Samples.site, "m8_catalogue_reference") { world =>
        val reference = accepted(world.carried.metadata(Bundle.Scope(None))).reference
          .getOrElse(fail("catalogue reference metadata"))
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
          reference
        )
        val codec = BundleEncoding.withManifests(ManifestEncoding())
        assertEquals(accepted(codec.manifest(codec.manifest(manifest))).reference, reference)
      }
  }
