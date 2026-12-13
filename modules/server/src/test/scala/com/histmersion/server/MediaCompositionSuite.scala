package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.principal.Principal
import domain.library.Citekey
import domain.media.assets.{Asset, Bytes, MediaItem, Mime, Name, NewFigure, PictureTarget, ProviderAsset, Rights}

import munit.FunSuite

final class MediaCompositionSuite extends FunSuite:
  test("source and provider writers allocate distinct identities in the same composition"):
    val composition = TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
    val creator = Creator.Unattributed(Creator.Surface.Rest)
    val source = Asset.Source("media2026_source")
    val _ = composition.sources
      .put(Citekey("media2026_source"), AssetServiceContract.written, creator)
      .fold(problems => fail(problems.toString), identity)
    val figure = NewFigure(Name("source.png"), Mime("image/png"), Bytes.from(Vector[Byte](1)), None, None)
    val _ =
      composition.assets.addFigures(source, Vector(figure), creator).fold(problems => fail(problems.toString), identity)
    val first = composition.assets.detail(source, figure.name).fold(problems => fail(problems.toString), identity)
    val provider = ProviderAsset(
      Asset.Provider("fixture"),
      Asset.Key("one"),
      NewFigure(Name("provider.png"), Mime("image/png"), Bytes.from(Vector[Byte](2)), None, None),
      None,
      Rights.empty,
      Asset.Url("https://example.test/one"),
      None,
      None
    )
    val second = composition.pictures
      .save(provider, PictureTarget.Source(source), None, creator)
      .fold(problems => fail(problems.toString), _.asset)
    assert(first.uid != second.uid)
    assertEquals(composition.assets.detail(source, figure.name), Right(first))
    val page = composition.mediaReads
      .list(MediaItem.Query.all, Paging.first(Paging.Size(10)))
      .fold(problems => fail(problems.toString), identity)
    assertEquals(page.total, Paging.Total(2))
