package com.histmersion
package domain.media.assets

import domain.kernel.time.Year
import domain.media.MediaState

import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

final class AssetSuite extends FunSuite:
  test("Own provider keys are ordered by code point before completion and download"):
    val keys = Vector(Asset.Key("\uD800\uDC00"), Asset.Key("z"), Asset.Key("\uE000"), Asset.Key("Z"), Asset.Key("z-"))
    assertEquals(
      Asset.Key.ordered(keys),
      Vector(Asset.Key("Z"), Asset.Key("z"), Asset.Key("z-"), Asset.Key("\uE000"), Asset.Key("\uD800\uDC00"))
    )

  test("byte caps distinguish empty renditions from oversized bodies and retain the inclusive boundary"):
    val empty = Bytes.from(Vector.empty)
    val full = Bytes.from(Vector[Byte](1, 2))
    assert(!Bytes.exceeds(empty, Bytes.Limit(2L)))
    assert(!Bytes.admitted(empty, Bytes.Limit(2L)))
    assert(!Bytes.exceeds(full, Bytes.Limit(2L)))
    assert(Bytes.admitted(full, Bytes.Limit(2L)))
    assert(Bytes.exceeds(full, Bytes.Limit(1L)))

  test("figure updates advance at least one microsecond under a fixed or earlier clock"):
    val clock = Clock.fixed(Instant.parse("2026-01-02T03:04:05Z"), ZoneOffset.UTC)
    val stored = Asset.Time.of(clock)
    val later = Asset.Time.of(Clock.offset(clock, Duration.ofSeconds(1L)))
    val earlier = Asset.Time.of(Clock.offset(clock, Duration.ofSeconds(-1L)))
    val incremented = Asset.Time.of(Clock.offset(clock, Duration.ofNanos(1000L)))
    assertEquals(Asset.Time.advanced(stored = stored, offered = stored), incremented)
    assertEquals(Asset.Time.advanced(stored = stored, offered = earlier), incremented)
    assertEquals(Asset.Time.advanced(stored = stored, offered = later), later)

  test("provider names preserve master's ASCII safe-name grammar and length cap"):
    assertEquals(Name.importThumbnail(Asset.Key("File:Gate / à Rome.jpg")), Name("Gate_Rome.jpg.jpg"))
    assertEquals(
      Name.provider(Asset.Provider("met"), Asset.Key("123"), Name("Vase / à Rome")),
      Name("met-123-Vase_Rome")
    )
    assertEquals(Name.text(Name.provider(Asset.Provider("met"), Asset.Key("123"), Name.safe("x" * 200))).length, 180)

  test("HTTP image MIME types ignore parameters and case"):
    assertEquals(Mime.contentType(Mime("IMAGE/PNG; charset=binary")), Mime("image/png"))
    assert(Mime.image(Mime.contentType(Mime(" image/jpeg "))))
    assert(!Mime.image(Mime.contentType(Mime("text/html; charset=utf-8"))))
    assertEquals(Mime.imageType(Mime("IMAGE/PNG; charset=binary")), Some(Mime("image/png")))
    assertEquals(Mime.imageType(Mime("text/html; charset=utf-8")), None)

  test("local cover keys and filenames preserve master's trimming and safe-name rules"):
    assertEquals(Asset.Key.nonblank(Asset.Key(" 42 ")), Some(Asset.Key("42")))
    assertEquals(Asset.Key.nonblank(Asset.Key(" \t")), None)
    assertEquals(Name.calibre(Asset.Key("42"), Name("jpeg")), Name("cover-calibre-42.jpeg"))
    assertEquals(Name.calibre(Asset.Key("../../a á"), Name("png")), Name("cover-calibre-.._.._a_.png"))
    assertEquals(Name.coverThumbnail(Asset.Key("42")), Name("cover-42"))
    assertEquals(Asset.Url.calibre(Asset.Key("42")), Asset.Url("calibre:book/42"))
    assertEquals(Asset.Source.trimmed(Asset.Source(" source ")), Asset.Source("source"))

  test("asset dates accept one-sided and fully open periods and reject inversions"):
    assertEquals(Asset.Period.from(start = None, end = None), Right(Asset.Period.open))
    assert(Asset.Period.from(start = Some(Year(-1000L)), end = None).isRight)
    assert(Asset.Period.from(start = None, end = Some(Year(1000L))).isRight)
    assert(Asset.Period.from(start = Some(Year(-1L)), end = Some(Year(-1L))).isRight)
    assertEquals(
      Asset.Period.from(start = Some(Year(1000L)), end = Some(Year(-1000L))),
      Left(Asset.Problem.InvertedPeriod)
    )

  test("map roles and plans select their stored kind and ordinary roles select photographs"):
    Vector(MediaRole.LocatorMap, MediaRole.RouteMap, MediaRole.Map).foreach(role =>
      assertEquals(role.kind, Asset.Kind.Map)
    )
    assertEquals(MediaRole.Plan.kind, Asset.Kind.Plan)
    assertEquals(MediaRole.Image.kind, Asset.Kind.Photo)
    assertEquals(MediaState.empty.assets.size, 0)
    assertEquals(MediaState.empty.pictures.size, 0)
