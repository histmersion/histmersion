package com.histmersion
package domain.media.assets

import api.media.assets.Asset as WireAsset
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems

import munit.FunSuite

final class FigureUploadsSuite extends FunSuite:
  private def unused: AssetService = new AssetService:
    def admitted(source: Asset.Source): Either[Problems, Asset.Source] = Right(source)
    def locked(source: Asset.Source)(using Granted.MediaWrite): Either[Problems, Asset.Source] =
      fail("unexpected source lock")
    def figures(source: Asset.Source): Either[Problems, Vector[Asset]] = fail("unexpected storage read")
    def detail(source: Asset.Source, name: Name): Either[Problems, Asset] = fail("unexpected storage read")
    def show(uid: Id[Asset]): Either[Problems, Asset] = fail("unexpected storage read")
    def addFigures(source: Asset.Source, figures: Vector[NewFigure], creator: Creator)(using
        Granted.MediaWrite
    ): Either[Problems, AssetService.Count] = fail("a refused batch reached storage")
    def replaceFigures(source: Asset.Source, figures: Vector[NewFigure], creator: Creator)(using
        Granted.MediaWrite
    ): Either[Problems, AssetService.Count] = fail("unexpected replacement")
    def converted(source: Asset.Source, figures: Vector[NewFigure], creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, AssetService.Count] = fail("unexpected conversion")
    def patch(source: Asset.Source, name: Name, patch: Asset.Patch, creator: Creator)(using
        Granted.MediaWrite
    ): Either[Problems, Asset] = fail("unexpected metadata write")

  private def measured: NewFigure.Measure = new NewFigure.Measure:
    def file(name: Name, bytes: Bytes): NewFigure.File =
      NewFigure.File(name, bytes, Some(NewFigure.Width(7)), Some(NewFigure.Height(9)))

  private def input(name: WireAsset.Name, value: WireAsset.Base64): WireAsset.Input =
    WireAsset.Input(
      name,
      WireAsset.Mime("application/custom"),
      value,
      Some(WireAsset.Width(4)),
      None,
      Some(WireAsset.Sha256("ignored"))
    )

  test("upload decoding reads the type from the bytes, never from the client's claim"):
    val uploads = FigureUploads(unused, measured, Bytes.Limit(64L))
    val html = WireAsset.Input(
      WireAsset.Name("figure.png"),
      WireAsset.Mime("text/html"),
      WireAsset.Base64("PGh0bWw+PHNjcmlwdD48L3NjcmlwdD4="),
      None,
      None,
      None
    )
    val png = WireAsset.Input(
      WireAsset.Name("figure.html"),
      WireAsset.Mime("text/html"),
      WireAsset.Base64("iVBORw0KGgoAAAA="),
      None,
      None,
      None
    )
    val found = uploads.decode(Vector(html, png)).fold(problems => fail(problems.toString), identity)
    assertEquals(found.map(_.mime), Vector(Mime("application/octet-stream"), Mime("image/png")))

  test("upload decoding derives the MIME, sanitizes names, measures absent dimensions and computes the actual hash"):
    val uploads = FigureUploads(unused, measured, Bytes.Limit(4L))
    val found = uploads
      .decode(Vector(input(WireAsset.Name("folder/a b.bin"), WireAsset.Base64("AQID"))))
      .fold(problems => fail(problems.toString), identity)
    assertEquals(found.size, 1)
    assertEquals(found.head.name, Name("a-b.bin"))
    assertEquals(found.head.mime, Mime("application/octet-stream"))
    assertEquals(Bytes.vector(found.head.bytes), Vector[Byte](1, 2, 3))
    assertEquals(found.head.width, Some(NewFigure.Width(4)))
    assertEquals(found.head.height, Some(NewFigure.Height(9)))
    assertEquals(found.head.sha256, Bytes.sha256(Bytes.from(Vector[Byte](1, 2, 3))))

  test("a later malformed asset refuses the whole upload before storage"):
    given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
    val uploads = FigureUploads(unused, measured, Bytes.Limit(4L))
    val result = uploads.store(
      WireAsset.Source("source2026"),
      Vector(
        input(WireAsset.Name("ok.bin"), WireAsset.Base64("AQID")),
        input(WireAsset.Name("bad.bin"), WireAsset.Base64("%%%"))
      )
    )
    assert(result.isLeft)

  test("empty bytes and bytes over the configured bound are refused while an empty batch is accepted"):
    val uploads = FigureUploads(unused, measured, Bytes.Limit(2L))
    assert(uploads.decode(Vector(input(WireAsset.Name("empty.bin"), WireAsset.Base64("")))).isLeft)
    assert(uploads.decode(Vector(input(WireAsset.Name("large.bin"), WireAsset.Base64("AQID")))).isLeft)
    assertEquals(uploads.decode(Vector.empty), Right(Vector.empty))
